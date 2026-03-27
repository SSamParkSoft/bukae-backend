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

    def test_prepare_image_should_honor_transform_and_fill_fit(self):
        renderer = VisualRenderer(canvas_w=720, canvas_h=1280, target_fps=24, background_color="#123456")
        strategy = CpuStrategy()
        image_layer = SimpleNamespace(
            fit="fill",
            transform=SimpleNamespace(
                x=150.0,
                y=250.0,
                width=100.0,
                height=200.0,
                scaleX=2.0,
                scaleY=2.0,
                anchor=SimpleNamespace(x=0.5, y=0.5),
            ),
        )

        stream = renderer.prepare_image("image.png", image_layer, duration=5.0, strategy=strategy)
        compiled = _compile_video_stream(stream)

        assert "color=c=0x123456:s=720x1280" in compiled
        assert "scale=h=400:w=200" in compiled or "scale=w=200:h=400" in compiled
        assert "overlay=eof_action=pass:x=50:y=50" in compiled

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

    def test_composer_should_normalize_output_format(self):
        composer = Composer(work_dir="temp/test-job", task_id="test-job", target_fps=24, output_format=".mov")

        assert composer.output_format == "mov"


class TestFinalOutputArgs:
    def test_cpu_strategy_should_honor_requested_codec_and_bitrate(self):
        args = CpuStrategy().get_final_output_args(codec="hevc", bitrate="4M")

        assert args["vcodec"] == "libx265"
        assert args["tag:v"] == "hvc1"
        assert args["video_bitrate"] == "4M"
        assert "crf" not in args
