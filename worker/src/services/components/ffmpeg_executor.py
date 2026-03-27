import os
import shutil
import subprocess
import threading
import ffmpeg

from src.config import config
from src.logger import get_logger
from src.exceptions import RenderingError, WorkerError, ErrorCode

class FFmpegExecutor:
    """
    [FFmpeg 실행 전담 컴포넌트]
    조립된 FFmpeg 스트림을 받아 실제 프로세스를 실행하고,
    파이프라인 관리 및 에러 핸들링을 수행합니다.
    """

    def __init__(self, task_id: str):
        self.logger = get_logger(__name__, job_id=task_id)

    def run(self, v_stream, a_stream, output_path, duration, strategy, env_overrides=None):
        """
        FFmpeg 파이프라인(Generator -> Pipe -> Encoder) 실행
        """
        # 1. 인코더 인수 구성
        base_args = ['ffmpeg', '-y', '-hide_banner', '-loglevel', 'warning']
        input_args = ['-f', 'nut', '-i', 'pipe:0'] 
        
        # [Strategy] 인코딩 옵션 받아오기
        encoding_options = strategy.get_encoding_args()
        enc_args = []
        for k, v in encoding_options.items():
            enc_args.extend([f"-{k}", v])

        # 환경변수(CUDA 등) 적용
        custom_env = os.environ.copy()
        if env_overrides:
            custom_env.update(env_overrides)
        
        if config.USE_GPU_ACCELERATION:
             self.logger.info(f"🚀 [인코딩] GPU Strategy 적용 (Preset: {config.GPU_PRESET})")
        else:
             self.logger.info("💻 [인코딩] CPU Strategy 적용")

        cmd_args = base_args + input_args + enc_args + [output_path]
        
        self.logger.info("============== [FFmpeg 실행 정보] ==============")
        self.logger.info(f"👉 명령어: {' '.join(cmd_args)}")
        self.logger.info("================================================")

        try:
            # GPU 상태 로깅 (Optional)
            if config.USE_GPU_ACCELERATION:
                try:
                    gpu_id = custom_env.get("BUKAE_GPU_ID", custom_env.get("CUDA_VISIBLE_DEVICES", "0"))
                    gpu_stat = subprocess.check_output(['nvidia-smi', '--query-gpu=utilization.gpu,memory.used', '--format=csv,noheader,nounits', '-i', str(gpu_id)])
                    self.logger.info(f"📊 [GPU 상태] ID:{gpu_id} | {gpu_stat.decode().strip()}")
                except:
                    pass

            # 2. 인코더 프로세스 시작
            self.logger.debug("⚙️ [인코더] 프로세스 시작 대기중...")
            encoder_process = subprocess.Popen(
                cmd_args,
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                env=custom_env
            )
            
            # 3. 필터 그래프 생성 프로세스 시작 (Generator)
            # [Fix] Intermediate Stream Codec
            # Vorbis/MPEG4 등 Lossy 코덱 사용 시 DTS 오류 및 화질 저하 발생 -> Raw/PCM 강제
            source_stream = ffmpeg.output(v_stream, a_stream, 'pipe:', format='nut', acodec='pcm_s16le', vcodec='rawvideo')
            source_process = source_stream.run_async(pipe_stdout=True, pipe_stderr=True)
            
            # 4. 파이프 스트리밍 (Generator -> Encoder)
            # 5. 종료 대기
            timeout_val = max(duration * 2, 60)
            copy_state = {"error": None}

            def stream_pipe():
                try:
                    self.logger.debug("🔄 [파이프라인] 스트림 전송 중...")
                    shutil.copyfileobj(source_process.stdout, encoder_process.stdin, length=1024 * 1024)
                    self.logger.debug("✅ [파이프라인] 전송 완료")
                except (BrokenPipeError, OSError) as e:
                    self.logger.warning(f"🔌 [파이프라인] 조기 종료됨: {e}")
                except Exception as e:
                    copy_state["error"] = e
                finally:
                    if source_process.stdout:
                        source_process.stdout.close()
                    if encoder_process.stdin:
                        try:
                            encoder_process.stdin.close()
                        except OSError:
                            pass
                        finally:
                            # subprocess.communicate() 는 stdin 이 남아 있으면
                            # 내부적으로 flush() 를 시도합니다. 파이프 스트리밍
                            # 스레드가 이미 닫은 핸들을 다시 flush 하지 않도록
                            # 참조를 제거해 둡니다.
                            encoder_process.stdin = None

            copy_thread = threading.Thread(target=stream_pipe, name=f"ffmpeg-pipe-{output_path}", daemon=True)
            copy_thread.start()
            copy_thread.join(timeout=timeout_val)

            if copy_thread.is_alive():
                self.logger.error(f"❌ [파이프라인] 소스 스트림 전송 시간 초과 ({timeout_val}초) -> 강제 종료")
                source_process.kill()
                encoder_process.kill()
                copy_thread.join(timeout=5)
                _, enc_stderr = encoder_process.communicate()
                _, src_stderr = source_process.communicate()
                raise RenderingError(
                    "FFmpeg 소스 스트림 전송 시간 초과",
                    details={
                        "encoder_stderr": enc_stderr.decode('utf-8', errors='replace') if enc_stderr else "",
                        "source_stderr": src_stderr.decode('utf-8', errors='replace') if src_stderr else "",
                    },
                    retryable=True
                )

            if copy_state["error"] is not None:
                raise RenderingError(
                    "FFmpeg 파이프라인 스트림 전송 실패",
                    details={"error": str(copy_state["error"])},
                    original_exception=copy_state["error"]
                )

            try:
                _, enc_stderr = encoder_process.communicate(timeout=timeout_val)
            except subprocess.TimeoutExpired:
                 self.logger.error(f"❌ [인코더] 시간 초과 ({timeout_val}초) -> 강제 종료")
                 encoder_process.kill()
                 _, enc_stderr = encoder_process.communicate()

            _, src_stderr = source_process.communicate()
            
            # 6. 결과 확인
            if encoder_process.returncode != 0:
                error_log = enc_stderr.decode('utf-8') if enc_stderr else "로그 없음"
                is_oom = encoder_process.returncode in [-9, 137]
                
                if is_oom:
                     self.logger.warning(f"⚠️ [인코더] 메모리 부족(OOM) 가능성 감지 (Code: {encoder_process.returncode})")

                self.logger.error("🛑 [인코더 오류 로그] -----------------------")
                for line in error_log.splitlines()[-20:]:
                    self.logger.error(f"   {line}")
                
                raise RenderingError("FFmpeg 인코딩 실패", details={"stderr": error_log}, retryable=is_oom)
                
            if source_process.returncode != 0:
                error_log = src_stderr.decode('utf-8') if src_stderr else "로그 없음"
                self.logger.error("🛑 [필터 생성기 오류 로그] ---------------------")
                for line in error_log.splitlines()[-20:]:
                    self.logger.error(f"   {line}")
                raise RenderingError("FFmpeg 필터 그래프 생성 실패", details={"stderr": error_log})

            self.logger.info(f"✨ [성공] 인코딩 완료 (PID: {encoder_process.pid})")

        except OSError as e:
            self.logger.error(f"❌ [시스템 오류] 프로세스를 실행할 수 없습니다: {e}", exc_info=True)
            raise WorkerError(
                code=ErrorCode.SYS_INTERNAL_ERROR,
                message="FFmpeg 프로세스 실행 불가",
                details={"output_path": output_path, "error": str(e)},
                retryable=False,
                original_exception=e,
            )
