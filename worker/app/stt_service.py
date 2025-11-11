#!/usr/bin/env python3
import ffmpeg
import os
import logging
import uuid
import time
import sys
import traceback
from billiard import Process, Manager
import signal
import faulthandler

# ----------------------------
# 로깅 및 faulthandler 설정
# ----------------------------
import json

logger = logging.getLogger("stt_worker")
# faster_whisper 로그는 INFO로 유지
logging.getLogger("faster_whisper").setLevel(logging.INFO)

# faulthandler: 시그널로 스택 덤프 가능하게 설정
faulthandler.enable(file=sys.stderr, all_threads=True)


# 디버깅을 위해 현재 스택 상태를 덤프합니다.
def _dump_stack_signal(signum, frame):
    logger.warning("Received signal %s — dumping stacks...", signum)
    traceback.print_stack(frame)
    faulthandler.dump_traceback(file=sys.stderr, all_threads=True)


# SIGUSR1 -> 스택 덤프 콜백 바인딩 (유닉스)
signal.signal(signal.SIGUSR1, _dump_stack_signal)


# ----------------------------
# STT 핵심 로직 (모델 주입 형태)
# ----------------------------
# 비디오에서 오디오를 추출하고 STT를 수행합니다.
def transcribe_audio_from_video_core(video_path: str, model, beam_size: int = 1) -> dict:
    logger.info(f"[core] Starting STT for video: {video_path}")
    unique_id = uuid.uuid4()
    audio_path = f"/tmp/{unique_id}_temp_audio.wav"

    try:
        logger.info(f"[core] Extracting audio to {audio_path} (16kHz, mono, WAV)...")
        t0 = time.time()
        (
            ffmpeg
            .input(video_path)
            .filter('loudnorm')
            .output(audio_path, acodec='pcm_s16le', ar='16000', ac=1)
            .run(overwrite_output=True, quiet=False)
        )
        logger.info(f"[core] Audio extraction complete. took {time.time()-t0:.2f}s")

        # 파일 존재 및 크기 체크
        if not os.path.exists(audio_path):
            logger.error("[core] Audio file was not created.")
            return {}
        size = os.path.getsize(audio_path)
        logger.info(f"[core] Extracted audio size: {size} bytes")
        if size < 1024:
            logger.error("[core] Extracted audio is suspiciously small (<1KB). Aborting.")
            return {}

        logger.info(f"[core] Transcribing audio with model on device {getattr(model, 'device', 'unknown')} ...")
        t1 = time.time()
        segments_generator, info = model.transcribe(
            audio_path,
            language=None,  # 자동 언어 감지 활성화 (다국어)
            beam_size=beam_size,
            vad_filter=True,
            vad_parameters=dict(min_silence_duration_ms=500)
        )

        # info may be object or dict-like
        language = getattr(info, "language", None) or (info.get("language") if isinstance(info, dict) else "unknown")
        lang_prob = getattr(info, "language_probability", None) or (info.get("language_probability") if isinstance(info, dict) else "n/a")
        logger.info(f"[core] Language detected: {language} (prob: {lang_prob})")

        transcript = {}
        count = 0
        for segment in segments_generator:
            count += 1
            start_time = round(segment.start, 2)
            end_time = round(segment.end, 2)
            text = segment.text.strip()
            logger.info(f"[core] Segment #{count}: [{start_time} - {end_time}] {text}")
            transcript[f"{start_time}-{end_time}"] = text

        logger.info(f"[core] Transcription finished. segments: {count}, took {time.time()-t1:.2f}s (total {time.time()-t0:.2f}s)")
        return transcript

    except Exception as e:
        logger.exception(f"[core] Failed during STT process for {video_path}: {e}", exc_info=True)
        return {}
    finally:
        # 항상 임시 오디오 삭제
        if os.path.exists(audio_path):
            try:
                os.remove(audio_path)
                logger.info(f"[core] Removed temporary audio file: {audio_path}")
            except Exception:
                logger.warning("[core] Failed to remove temporary audio file.", exc_info=True)


# ----------------------------
# 서브프로세스 워커 (모델을 해당 프로세스에서 초기화)
# ----------------------------
# 별도 프로세스에서 STT 모델을 초기화하고 실행합니다.
def _worker_transcribe(video_path: str, return_dict, model_size: str = "base", beam_size: int = 1):
    try:
        device = os.getenv("WHISPER_DEVICE")
        if not device:
            raise ValueError("WHISPER_DEVICE 환경 변수가 설정되지 않았습니다.")
        logger.info(f"[worker] Initializing model '{model_size}' on device '{device}' ...")
        # 모델은 워커 프로세스 내부에서 초기화 (faster-whisper)
        from faster_whisper import WhisperModel
        model = WhisperModel(model_size, device=device)
        logger.info("[worker] Model initialized successfully.")
        result = transcribe_audio_from_video_core(video_path, model, beam_size=beam_size)
        return_dict['ok'] = True
        return_dict['result'] = result
    except Exception as e:
        logger.exception("[worker] Exception in worker_transcribe:", exc_info=True)
        return_dict['ok'] = False
        return_dict['error'] = traceback.format_exc()

# 타임아웃을 적용하여 안전하게 STT를 실행합니다.
def transcribe_with_timeout(video_path: str, timeout: int = None, model_size: str = "base", beam_size: int = 1) -> dict:
    if timeout is None:
        stt_timeout_str = os.getenv("STT_TIMEOUT")
        if not stt_timeout_str:
            raise ValueError("STT_TIMEOUT 환경 변수가 설정되지 않았습니다.")
        try:
            timeout = int(stt_timeout_str)
        except ValueError:
            raise ValueError(f"STT_TIMEOUT 환경 변수 값 '{stt_timeout_str}'이 유효한 정수가 아닙니다.")
        
    manager = Manager()
    return_dict = manager.dict()
    p = Process(target=_worker_transcribe, args=(video_path, return_dict, model_size, beam_size))
    logger.info(f"[main] Starting worker process for {video_path} with timeout={timeout}s ...")
    p.start()
    p.join(timeout)
    if p.is_alive():
        logger.error("[main] Worker exceeded timeout. Terminating process.")
        p.terminate()
        p.join()
        return {}
    # 완료된 경우
    if return_dict.get('ok'):
        return return_dict.get('result', {})
    else:
        logger.error("[main] Worker failed: %s", return_dict.get('error'))
        return {}


# ----------------------------
# 스크립트 실행부
# ----------------------------
# CLI 환경에서 STT 서비스를 실행합니다.
def _cli_main():
    import argparse
    parser = argparse.ArgumentParser(description="Safe STT using faster-whisper (tiny) with timeout")
    parser.add_argument("video", nargs="?", default="test.mp4", help="Input video file path (default: test.mp4)")
    parser.add_argument("--timeout", type=int, default=60, help="Timeout seconds for transcription (default 60)")
    parser.add_argument("--model", type=str, default="base", help="Model size to use (tiny, small, base, ...). Default: base")
    parser.add_argument("--beam", type=int, default=1, help="Beam size for decoding (default 1)")
    args = parser.parse_args()

    video_path = args.video
    if not os.path.exists(video_path):
        logger.error("Video file not found: %s", video_path)
        sys.exit(2)

    logger.info("Running safe transcription: video=%s, timeout=%s, model=%s, beam=%s",
                video_path, args.timeout, args.model, args.beam)

    start = time.time()
    result = transcribe_with_timeout(video_path, timeout=args.timeout, model_size=args.model, beam_size=args.beam)
    elapsed = time.time() - start
    logger.info("Transcription run completed in %.2f seconds", elapsed)
    # pretty print
    import json
    print(json.dumps(result, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    _cli_main()