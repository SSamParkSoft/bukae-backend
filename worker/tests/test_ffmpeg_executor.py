from types import SimpleNamespace
import io

import pytest

from src.exceptions import ErrorCode, WorkerError
from src.services.components.ffmpeg_executor import FFmpegExecutor


class TestFFmpegExecutor:
    def test_run_should_wrap_spawn_failures_with_worker_error(self, mocker):
        mocker.patch(
            "src.services.components.ffmpeg_executor.subprocess.Popen",
            side_effect=OSError("ffmpeg not found"),
        )

        executor = FFmpegExecutor("job-1")
        strategy = SimpleNamespace(get_encoding_args=lambda: {})

        with pytest.raises(WorkerError) as exc_info:
            executor.run(None, None, "/tmp/out.mp4", duration=5.0, strategy=strategy)

        error = exc_info.value
        assert error.code == ErrorCode.SYS_INTERNAL_ERROR
        assert error.retryable is False
        assert "ffmpeg not found" in error.details["error"]

    def test_run_should_clear_closed_encoder_stdin_before_communicate(self, mocker):
        class FakeEncoderProcess:
            def __init__(self):
                self.stdin = io.BytesIO()
                self.stdout = io.BytesIO()
                self.stderr = io.BytesIO(b"")
                self.returncode = 0
                self.pid = 1234
                self.communicate_called = False

            def communicate(self, timeout=None):
                self.communicate_called = True
                assert self.stdin is None
                return b"", self.stderr.read()

            def kill(self):
                self.returncode = -9

        class FakeSourceProcess:
            def __init__(self):
                self.stdout = io.BytesIO(b"frame-bytes")
                self.stderr = io.BytesIO(b"")
                self.returncode = 0

            def communicate(self):
                return b"", self.stderr.read()

            def kill(self):
                self.returncode = -9

        class FakeOutputStream:
            def __init__(self, process):
                self.process = process

            def run_async(self, pipe_stdout=True, pipe_stderr=True):
                return self.process

        encoder_process = FakeEncoderProcess()
        source_process = FakeSourceProcess()

        mocker.patch("src.services.components.ffmpeg_executor.config.USE_GPU_ACCELERATION", False)
        mocker.patch(
            "src.services.components.ffmpeg_executor.subprocess.Popen",
            return_value=encoder_process,
        )
        mocker.patch(
            "src.services.components.ffmpeg_executor.ffmpeg.output",
            return_value=FakeOutputStream(source_process),
        )

        executor = FFmpegExecutor("job-2")
        strategy = SimpleNamespace(get_encoding_args=lambda: {})

        executor.run(
            "video-stream",
            "audio-stream",
            "/tmp/out.mp4",
            duration=5.0,
            strategy=strategy,
        )

        assert encoder_process.communicate_called is True
