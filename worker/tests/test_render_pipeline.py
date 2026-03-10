from pathlib import Path
from types import SimpleNamespace

import ffmpeg

from src.services.components.visual_renderer import VisualRenderer
from src.services.composer import Composer
from src.services.strategies.cpu import CpuStrategy


def _compile_video_stream(stream) -> str:
    cmd = ffmpeg.compile(ffmpeg.output(stream, "out.mp4"), overwrite_output=True)
    return " ".join(cmd)


class TestVisualRendererFpsNormalization:
    def test_prepare_image_should_apply_target_fps(self):
        renderer = VisualRenderer(target_fps=24)
        strategy = CpuStrategy()
        image_layer = SimpleNamespace(fit="contain")

        stream = renderer.prepare_image("image.png", image_layer, duration=5.0, strategy=strategy)
        compiled = _compile_video_stream(stream)

        assert "fps=fps=24:round=up" in compiled

    def test_prepare_video_should_apply_target_fps(self):
        renderer = VisualRenderer(target_fps=24)
        strategy = CpuStrategy()
        video_layer = SimpleNamespace(
            trimStart=0.0,
            trimEnd=4.0,
            loop=True,
            fit="contain",
        )

        stream = renderer.prepare_video("video.mp4", video_layer, duration=5.0, strategy=strategy)
        compiled = _compile_video_stream(stream)

        assert "fps=fps=24:round=up" in compiled


class TestComposerFpsNormalization:
    def test_normalize_input_streams_should_apply_target_fps(self):
        composer = Composer(work_dir="temp/test-job", task_id="test-job", target_fps=24)

        v_streams, _ = composer._normalize_input_streams(["scene_1.mp4", "scene_2.mp4"])
        compiled = _compile_video_stream(v_streams[0])

        assert "fps=fps=24:round=up" in compiled

    def test_get_composition_gpu_id_should_accept_path_work_dir(self):
        composer = Composer(work_dir=Path("temp/test-job"), task_id="test-job", target_fps=24)

        gpu_id = composer._get_composition_gpu_id()

        assert isinstance(gpu_id, int)
