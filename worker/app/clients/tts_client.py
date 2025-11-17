import logging
import os
import subprocess
import shutil
from gtts import gTTS, gTTSError

logger = logging.getLogger(__name__)


def _build_atempo_filter(speed: float) -> str:
    """
    ffmpeg atempo 필터 체인을 생성합니다.
    atempo는 단일 필터에서 0.5~2.0 범위만 허용하므로, 범위를 벗어나면 체인으로 분해합니다.
    예: speed=4.0 -> "atempo=2.0,atempo=2.0"
    """
    if speed <= 0:
        raise ValueError("speed는 0보다 커야 합니다.")

    if speed < 0.5:
        # 너무 느린 속도는 atempo로 지원하지 않음(0.5 미만)
        # 필요하면 pitch shift 등의 방법으로 처리해야 함. 여기서는 예외를 던집니다.
        raise ValueError("최소 atempo 허용값은 0.5입니다. 더 느리게 하려면 별도 로직이 필요합니다.")

    parts = []
    remaining = speed

    # 빠른 속도(>2.0)일 때 2.0 단위로 분해
    while remaining > 2.0:
        parts.append("atempo=2.0")
        remaining /= 2.0

    # 남은 부분(0.5~2.0 범위) 추가
    parts.append(f"atempo={remaining:.6f}")
    return ",".join(parts)


def generate_audio_from_text(
    text: str,
    output_path: str,
    lang: str = "ko",
    speed: float = 1.0,
    auto_speed: bool = False,
    ffmpeg_cmd: str = "ffmpeg",
    **gtts_kwargs
) -> str:
    """
    텍스트를 gTTS로 음성 생성하고, 필요 시 ffmpeg로 재생 속도(speed) 조정까지 수행합니다.

    Args:
        text (str): 변환할 텍스트.
        output_path (str): 출력 파일(MP3) 경로.
        lang (str): 언어 코드 (기본 'ko').
        speed (float): 재생 속도 배율 (1.0이면 변경 없음).
        auto_speed (bool): True면 텍스트 길이에 따라 speed를 자동 결정.
        ffmpeg_cmd (str): ffmpeg 실행 명령(컨테이너 환경에 맞게 변경 가능).
        **gtts_kwargs: gTTS에 전달할 추가 인자 (예: tld='co.uk', slow=True).

    Returns:
        str: 생성된 음성 파일 경로.

    Raises:
        ValueError: 입력 유효성 검사 실패 시.
        gTTSError: gTTS 에러 발생 시.
        EnvironmentError: ffmpeg가 필요하지만 찾을 수 없을 경우.
        Exception: 기타 처리 중 오류 발생 시.
    """
    if not text or not text.strip():
        raise ValueError("음성으로 변환할 텍스트가 비어있습니다.")

    if auto_speed:
        text_len = len(text)
        # 간단한 규칙: 문자 수 기준 자동 배속 (원하시면 조정 가능)
        if text_len < 50:
            speed = 1.0
        elif text_len < 200:
            speed = 1.2
        elif text_len < 400:
            speed = 1.4
        else:
            speed = 1.6
        logger.info(f"auto_speed 적용: 텍스트 길이={text_len}, speed={speed}")

    if speed <= 0:
        raise ValueError("speed는 0보다 큰 값이어야 합니다.")

    # ffmpeg가 필요한 경우(= speed != 1.0) ffmpeg 명령이 존재하는지 확인
    needs_ffmpeg = (abs(speed - 1.0) > 1e-9)
    if needs_ffmpeg and not shutil.which(ffmpeg_cmd):
        raise EnvironmentError(f"ffmpeg 실행 파일을 찾을 수 없습니다 ('{ffmpeg_cmd}'). 컨테이너에 ffmpeg가 설치되어 있는지 확인하세요.")

    try:
        os.makedirs(os.path.dirname(output_path) or ".", exist_ok=True)

        if not needs_ffmpeg:
            # 단순 저장
            tts = gTTS(text=text, lang=lang, **gtts_kwargs)
            tts.save(output_path)
        else:
            # 임시 파일 생성 -> ffmpeg로 atempo 적용 -> 결과 저장
            base_name, ext = os.path.splitext(output_path)
            temp_path = f"{base_name}_temp{ext}"

            # gTTS 호출 (slow는 gtts의 slow 옵션이며, 우리는 속도 변경을 ffmpeg로 수행)
            # 기본적으로 slow는 False로 두는 편이 안전
            gtts_kwargs.setdefault("slow", False)
            tts = gTTS(text=text, lang=lang, **gtts_kwargs)
            tts.save(temp_path)

            # atempo 필터 문자열 생성 (제약 고려)
            atempo_filter = _build_atempo_filter(speed)

            ffmpeg_command = [
                ffmpeg_cmd,
                "-i", temp_path,
                "-filter:a", atempo_filter,
                "-y",
                output_path
            ]

            logger.info(f"ffmpeg 실행: {' '.join(ffmpeg_command)}")
            subprocess.run(ffmpeg_command, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            # 임시 파일 정리
            try:
                os.remove(temp_path)
            except OSError:
                logger.warning(f"임시 파일을 삭제하지 못했습니다: {temp_path}")

        logger.info(f"텍스트를 음성으로 변환 완료: {output_path} (lang={lang}, speed={speed}, auto_speed={auto_speed}, kwargs={gtts_kwargs})")
        return output_path

    except gTTSError as e:
        logger.error("gTTS 오류 발생", exc_info=True)
        raise gTTSError(f"gTTS 음성 생성 오류: {e}") from e
    except subprocess.CalledProcessError as e:
        logger.error("ffmpeg 처리 중 오류", exc_info=True)
        raise Exception(f"ffmpeg 오디오 처리 중 오류가 발생했습니다: {e}") from e
    except Exception as e:
        logger.error("예상치 못한 오류", exc_info=True)
        raise Exception(f"음성 생성 중 오류가 발생했습니다: {e}") from e


# ---------------------------
# 테스트 블록
# ---------------------------
if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)

    # 테스트 1: 기본 (1.0x)
    try:
        p = generate_audio_from_text("안녕하세요. 기본 속도 테스트입니다.", "out_normal.mp3", lang="ko", speed=1.0)
        print("테스트1 성공:", p)
    except Exception as e:
        print("테스트1 실패:", e)

    # 테스트 2: 수동 배속 1.5x
    try:
        p = generate_audio_from_text("빠른 재생 예시입니다. 1.5배속으로 생성됩니다.", "out_1_5x.mp3", lang="ko", speed=1.5)
        print("테스트2 성공:", p)
    except Exception as e:
        print("테스트2 실패:", e)

    # 테스트 3: auto_speed=True (긴 텍스트)
    try:
        long_text = "이 문장은 매우 깁니다. " * 40
        p = generate_audio_from_text(long_text, "out_auto_fast.mp3", lang="ko", auto_speed=True)
        print("테스트3 성공:", p)
    except Exception as e:
        print("테스트3 실패:", e)

    # 테스트 4: 너무 느린 속도 예외
    try:
        generate_audio_from_text("느리게 시도", "out_slow.mp3", lang="ko", speed=0.3)
    except ValueError as e:
        print("테스트4(예상오류) 성공:", e)
    except Exception as e:
        print("테스트4 실패(예상외):", e)
