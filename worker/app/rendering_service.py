import logging
import os
import tempfile
from typing import Optional, List, Dict

from moviepy.editor import (
    VideoFileClip,
    TextClip,
    ImageClip,
    CompositeVideoClip,
    concatenate_videoclips,
)
from moviepy.video.fx import crop as crop_fx
import ffmpeg  # ffmpeg-python이 설치된 경우, rewrap 헬퍼로 사용 (선택 사항)

logger = logging.getLogger(__name__)
logging.basicConfig(level=logging.INFO)
logging.getLogger('moviepy').setLevel(logging.DEBUG)  # moviepy 로거 레벨을 DEBUG로 설정

# 숏폼 비디오 상수
SHORTS_W = 1080
SHORTS_H = 1920
MAX_DURATION = 60.0  # 초
EPS = 0.05  # 시간 계산 시 정확한 끝점을 피하기 위한 작은 안전 마진


# -----------------------
# 유틸리티 함수
# -----------------------
def safe_close_clip(clip):
    """클립을 닫고, 연결된 임시 이미지 파일이 있다면 삭제합니다."""
    try:
        if clip is None:
            return
        if hasattr(clip, "close"):
            clip.close()
        # 클립에 연결해둔 임시 이미지 경로 정리
        tmp_path = getattr(clip, "_temp_image_path", None)
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.remove(tmp_path)
            except Exception:
                logger.debug("임시 이미지 삭제 실패 %s", tmp_path)
    except Exception:
        logger.exception("클립을 닫는 중 오류 발생")


def make_text_clip_fallback(
    text: str,
    fontsize: int,
    duration: float,
    pos=('center', 'bottom'),
    font_path: Optional[str] = None,
):
    """
    TextClip(ImageMagick) 생성을 시도하고, 실패 시 PIL -> ImageClip 대체 방식을 사용합니다.
    반환된 클립은 safe_close_clip()으로 닫아야 합니다.
    """
    try:
        font_arg = font_path if font_path else None
        # 텍스트 줄바꿈을 위해 width를 지정합니다. (비디오 너비의 90%)
        text_width = SHORTS_W * 0.9
        txt = TextClip(
            text,
            fontsize=fontsize,
            font=font_arg,
            color='white',
            stroke_color='black',
            stroke_width=2,
            method='caption',
            size=(text_width, None),
        )
        txt = txt.set_duration(duration).set_pos(pos)
        return txt
    except Exception as e:
        logger.warning("TextClip 생성 실패 (ImageMagick 없거나 오류). PIL ImageClip 대체 방식으로 전환. 오류: %s", e)
        # PIL 대체 방식
        try:
            from PIL import Image, ImageDraw, ImageFont
        except Exception as e2:
            logger.exception("PIL 사용 불가 및 TextClip 실패. 텍스트를 렌더링할 수 없습니다. %s", e2)
            raise

        # 폰트 선택
        try:
            if font_path and os.path.exists(font_path):
                pil_font = ImageFont.truetype(font_path, fontsize)
            else:
                pil_font = ImageFont.load_default()
        except Exception:
            pil_font = ImageFont.load_default()

        # 크기 추정
        dummy = Image.new("RGBA", (10, 10))
        draw = ImageDraw.Draw(dummy)
        w, h = draw.textsize(text, font=pil_font)
        padding = 20
        img_w, img_h = w + padding * 2, h + padding * 2

        img = Image.new("RGBA", (img_w, img_h), (0, 0, 0, 0))
        draw = ImageDraw.Draw(img)

        # 간단한 테두리 효과: 흰색 텍스트 뒤에 약간 어긋난 검은색 텍스트를 그려 구현
        x, y = padding, padding // 2
        stroke_range = 1
        for dx in range(-stroke_range, stroke_range + 1):
            for dy in range(-stroke_range, stroke_range + 1):
                draw.text((x + dx, y + dy), text, font=pil_font, fill=(0, 0, 0, 200))
        draw.text((x, y), text, font=pil_font, fill=(255, 255, 255, 255))

        tmp_file = tempfile.NamedTemporaryFile(suffix=".png", delete=False)
        tmp_file_path = tmp_file.name
        tmp_file.close()
        img.save(tmp_file_path, "PNG")

        clip = ImageClip(tmp_file_path).set_duration(duration).set_pos(pos)
        # 정리를 위해 임시 파일 경로를 첨부
        clip._temp_image_path = tmp_file_path
        return clip


def clamp_time(val: Optional[float], max_t: float) -> Optional[float]:
    """시간 값을 [0, max_t - EPS] 범위로 제한합니다. val이 None이면 None을 반환합니다."""
    if val is None:
        return None
    try:
        t = float(val)
    except Exception:
        return None
    if t < 0:
        t = 0.0
    if t > max_t:
        t = max(0.0, max_t - EPS)
    if t >= max_t:
        t = max(0.0, max_t - EPS)
    return t


def fit_clip_to_shorts(clip: VideoFileClip, target_w=SHORTS_W, target_h=SHORTS_H):
    """클립을 리사이즈하고 크롭하여 target_w x target_h 크기로 맞춥니다."""
    if clip.w == target_w and clip.h == target_h:
        return clip

    scale = max(target_w / clip.w, target_h / clip.h)
    new_w = int(round(clip.w * scale))
    new_h = int(round(clip.h * scale))
    clip_resized = clip.resize(newsize=(new_w, new_h))

    x_center = new_w // 2
    y_center = new_h // 2
    clipped = crop_fx.crop(
        clip_resized,
        width=target_w,
        height=target_h,
        x_center=x_center,
        y_center=y_center,
    )
    if clip_resized is not clipped and clip_resized is not clip:
        try:
            clip_resized.close()
        except Exception:
            pass
    return clipped


# -----------------------
# 메인 렌더링 함수
# -----------------------
def render_video(
    editing_plan: Dict,
    original_video_path: str,
    output_path: str = "final_shorts.mp4",
    max_duration: float = MAX_DURATION,
    target_w: int = SHORTS_W,
    target_h: int = SHORTS_H,
    rewrap: bool = False,
    font_path: Optional[str] = "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf",
    preset: str = "medium",
    crf: int = 23,
    threads: int = 4,
):
    """
    editing_plan에 따라 비디오를 렌더링하여 숏폼 호환 세로 비디오를 생성합니다.
    """
    logger.info("render_video 시작. load_path=%s rewrap=%s", original_video_path, rewrap)
    temp_rewrapped = None
    load_path = original_video_path

    # 선택 사항: 타임스탬프 수정을 위한 rewrap
    if rewrap:
        try:
            tmp = tempfile.NamedTemporaryFile(suffix=".mp4", delete=False)
            temp_rewrapped = tmp.name
            tmp.close()
            (
                ffmpeg
                .input(original_video_path)
                .output(temp_rewrapped, c='copy', fflags='+genpts', avoid_negative_ts='1')
                .overwrite_output()
                .run(quiet=True)
            )
            logger.info("원본 파일을 %s로 rewrap했습니다.", temp_rewrapped)
            load_path = temp_rewrapped
        except Exception as e:
            logger.warning("Rewrap 실패, 원본 파일 사용. %s", e)
            if temp_rewrapped and os.path.exists(temp_rewrapped):
                try:
                    os.remove(temp_rewrapped)
                except Exception:
                    pass
            temp_rewrapped = None
            load_path = original_video_path

    original_video = None
    final_clips = []
    subtitle_clips = []
    overlay_clips = []
    created_clips_to_close = []

    try:
        original_video = VideoFileClip(load_path)
        source_duration = original_video.duration
        logger.info("원본 비디오 길이: %.3fs (w=%d h=%d)", source_duration, original_video.w, original_video.h)

        def clamp_source(t):
            return clamp_time(t, source_duration)

        # -----------------------
        # 1) 서브클립 생성
        # -----------------------
        for clip_info in editing_plan.get("clips", []):
            start_time = clamp_source(clip_info.get("start", 0.0))
            end_time = clamp_source(clip_info.get("end", source_duration))

            if end_time <= start_time:
                logger.warning("길이가 0 이하인 클립은 건너뜁니다: start=%s end=%s", start_time, end_time)
                continue

            sub = original_video.subclip(start_time, end_time)
            if sub.audio:
                try:
                    sub = sub.set_audio(sub.audio.set_duration(max(0, sub.duration - EPS)))
                except Exception:
                    logger.debug("서브클립 오디오 길이 설정 실패")

            sub_fitted = fit_clip_to_shorts(sub, target_w=target_w, target_h=target_h)
            if sub is not sub_fitted:
                safe_close_clip(sub)
            final_clips.append(sub_fitted)
            created_clips_to_close.append(sub_fitted)

        if not final_clips:
            fitted_original = fit_clip_to_shorts(original_video, target_w=target_w, target_h=target_h)
            final_clips = [fitted_original]
            created_clips_to_close.append(fitted_original)

        final_video = concatenate_videoclips(final_clips, method="compose") if len(final_clips) > 1 else final_clips[0]
        final_duration = final_video.duration
        logger.info("연결된 비디오 길이 (자르기 전): %.3fs", final_duration)

        if final_duration > max_duration:
            logger.info("최종 비디오를 %.3fs로 자릅니다.", max_duration)
            final_video = final_video.subclip(0, max_duration - EPS)

        # -----------------------
        # 2) 자막 생성
        # -----------------------
        video_duration = final_video.duration
        for sub_info in editing_plan.get("subtitles", []):
            text = sub_info.get("text", "")
            start_time = clamp_time(sub_info.get("start", 0.0), video_duration) or 0.0
            end_time = clamp_time(sub_info.get("end", start_time + 2.0), video_duration) or (start_time + 2.0)
            duration = max(0.0, end_time - start_time)
            if duration <= 0:
                continue

            style = sub_info.get("style", "basic")
            fontsize = 96 if style == "highlight" else 72

            try:
                txt_clip = make_text_clip_fallback(
                    text,
                    fontsize=fontsize,
                    duration=duration - EPS if duration > EPS else duration,
                    pos=('center', 'bottom'),
                    font_path=font_path,
                )
                txt_clip = txt_clip.set_start(start_time).set_pos(('center', 'bottom')).set_duration(duration)
                subtitle_clips.append(txt_clip)
                created_clips_to_close.append(txt_clip)
            except Exception:
                logger.exception("자막 클립 생성 실패: %s", text)

        # -----------------------
        # 3) 오버레이
        # -----------------------
        for overlay_info in editing_plan.get("overlays", []):
            try:
                if overlay_info.get("type") == "image" and os.path.exists(overlay_info.get("path", "")):
                    s = clamp_time(overlay_info.get("start", 0.0), final_video.duration) or 0.0
                    e = clamp_time(overlay_info.get("end", final_video.duration), final_video.duration) or final_video.duration
                    dur = max(0.0, e - s)
                    if dur <= 0:
                        continue
                    img_clip = ImageClip(overlay_info["path"]).set_start(s).set_duration(dur).set_pos(overlay_info.get("pos", ("center", "top")))
                    overlay_clips.append(img_clip)
                    created_clips_to_close.append(img_clip)
            except Exception:
                logger.exception("오버레이 생성 실패: %s", overlay_info)

        # -----------------------
        # 4) 합성 및 출력
        # -----------------------
        all_layers = [final_video] + subtitle_clips + overlay_clips
        result = CompositeVideoClip(all_layers)
        safe_dur = min(result.duration, max_duration - EPS)
        result = result.set_duration(max(0.0, safe_dur))

        if result.audio:
            try:
                result = result.set_audio(result.audio.set_duration(result.duration))
            except Exception:
                logger.debug("오디오 길이 설정 실패")

        if result.w != target_w or result.h != target_h:
            logger.info("최종 결과물을 %dx%d로 리사이즈합니다.", target_w, target_h)
            result = fit_clip_to_shorts(result, target_w=target_w, target_h=target_h)

        logger.info("최종 비디오를 %s에 저장합니다.", output_path)
        try:
            result.write_videofile(
                output_path,
                codec='libx264',
                audio_codec='aac',
                threads=threads,
                preset=preset,
                ffmpeg_params=["-avoid_negative_ts", "1", "-movflags", "+faststart", "-crf", str(crf)],
                verbose=True,
                logger='bar'
            )
        except AttributeError as e:
            if "'NoneType' object has no attribute 'stdout'" in str(e):
                logger.warning("⚠️ [render_video] Audio stream not found — exporting without audio.")
                result.write_videofile(
                    output_path,
                    codec="libx264",
                    audio=False,
                    threads=threads,
                    preset=preset,
                    ffmpeg_params=["-avoid_negative_ts", "1", "-movflags", "+faststart", "-crf", str(crf)],
                    verbose=True,
                    logger='bar'
                )
            else:
                raise
        finally:
            for c in created_clips_to_close:
                safe_close_clip(c)
            safe_close_clip(result)

    finally:
        safe_close_clip(original_video)
        if temp_rewrapped and os.path.exists(temp_rewrapped):
            try:
                os.remove(temp_rewrapped)
            except Exception:
                logger.debug("임시 rewrap 파일 삭제 실패: %s", temp_rewrapped)

    logger.info("비디오 렌더링 완료: %s", output_path)
    return output_path


# -----------------------
# 워터마크 유틸
# -----------------------
def apply_watermark(
    input_path: str,
    output_path: str,
    text: Optional[str] = None,
    font_path: Optional[str] = "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf",
):
    """비디오 하단 중앙에 워터마크를 적용합니다."""
    if text is None:
        text = os.getenv("DEFAULT_WATERMARK_TEXT", "샘플 텍스트")

    logger.info("워터마크 적용 중: %s", input_path)

    if not os.path.exists(input_path):
        logger.error(f"❌ apply_watermark: Input video file not found at {input_path}")
        raise FileNotFoundError(f"Input video not found: {input_path}")

    clip = watermark_clip = result = fitted = None
    try:
        clip = VideoFileClip(input_path)
        duration = clip.duration

        fontsize = 48
        watermark_clip = make_text_clip_fallback(
            text,
            fontsize=fontsize,
            duration=duration,
            pos=('center', 'bottom'),
            font_path=font_path,
        ).set_opacity(0.9).set_pos(('center', 'bottom')).set_duration(duration)

        fitted = fit_clip_to_shorts(clip, target_w=SHORTS_W, target_h=SHORTS_H)
        result = CompositeVideoClip([fitted, watermark_clip]).set_duration(fitted.duration)

        try:
            result.write_videofile(
                output_path,
                codec='libx264',
                audio_codec='aac',
                threads=4,
                preset='medium',
                ffmpeg_params=["-movflags", "+faststart"],
                verbose=True,
                logger=None
            )
        except AttributeError as e:
            if "'NoneType' object has no attribute 'stdout'" in str(e):
                logger.warning("⚠️ Audio stream not found — exporting without audio.")
                result.write_videofile(
                    output_path,
                    codec="libx264",
                    audio=False,
                    threads=4,
                    preset='medium',
                    ffmpeg_params=["-movflags", "+faststart"],
                    verbose=True,
                    logger=None
                )
            else:
                raise

        logger.info("워터마크 적용 완료: %s", output_path)
    finally:
        safe_close_clip(watermark_clip)
        safe_close_clip(result)
        safe_close_clip(fitted)
        safe_close_clip(clip)


# -----------------------
# 실행 예시
# -----------------------
if __name__ == "__main__":
    sample_plan = {
        "clips": [{"start": 0.0, "end": 10.0}],
        "subtitles": [{"text": "안녕하세요 숏폼!", "start": 1.0, "end": 3.5, "style": "highlight"}],
        "overlays": []
    }
    src = "input_video.mp4"
    out = "final_shorts.mp4"
    if os.path.exists(src):
        render_video(sample_plan, src, output_path=out, rewrap=False)
    else:
        logger.info("샘플 소스 '%s'를 찾을 수 없습니다. 테스트하려면 실제 파일로 교체하세요.", src)
