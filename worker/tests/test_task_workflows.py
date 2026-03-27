from types import SimpleNamespace
import sys
import types

import pytest
from celery.exceptions import Retry

if "tenacity" not in sys.modules:
    tenacity_stub = types.ModuleType("tenacity")
    tenacity_stub.retry = lambda *args, **kwargs: (lambda fn: fn)
    tenacity_stub.stop_after_attempt = lambda *args, **kwargs: None
    tenacity_stub.wait_exponential = lambda *args, **kwargs: None
    sys.modules["tenacity"] = tenacity_stub

if "supabase" not in sys.modules:
    supabase_stub = types.ModuleType("supabase")
    supabase_stub.Client = object
    supabase_stub.create_client = lambda *args, **kwargs: None
    sys.modules["supabase"] = supabase_stub

from src.services.notification import JobStatus
from src.tasks.auto_workflow import process_auto_video
from src.tasks.user_workflow import process_user_video


def _valid_payload():
    return {
        "videoId": "job-123",
        "videoTitle": "테스트 영상",
        "renderSettings": {
            "resolution": {"width": 1080, "height": 1920},
        },
        "audio": {
            "bgm": {"enabled": False},
            "voice": {"enabled": False},
        },
        "scenes": [],
    }


class TestTaskWorkflows:
    def test_auto_workflow_should_reraise_retry(self, mocker):
        mocker.patch("src.tasks.auto_workflow.execute_video_pipeline", side_effect=Retry("retry me"))
        mocker.patch("src.tasks.auto_workflow.update_status_task.apply_async")

        with pytest.raises(Retry):
            process_auto_video.run(_valid_payload())

    def test_user_workflow_should_reraise_retry(self, mocker):
        mocker.patch("src.tasks.user_workflow.execute_video_pipeline", side_effect=Retry("retry me"))
        mocker.patch("src.tasks.user_workflow.update_status_task.apply_async")

        with pytest.raises(Retry):
            process_user_video.run(_valid_payload())

    def test_auto_workflow_should_mark_invalid_payload_as_failed_when_task_id_exists(self, mocker):
        apply_async = mocker.patch("src.tasks.auto_workflow.update_status_task.apply_async")

        result = process_auto_video.run({"videoId": "job-999"})

        assert result == "INVALID_PAYLOAD"
        payload = apply_async.call_args.kwargs["args"][0]
        assert payload["jobId"] == "job-999"
        assert payload["status"] == JobStatus.FAILED.value
