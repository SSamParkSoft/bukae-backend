from types import SimpleNamespace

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
