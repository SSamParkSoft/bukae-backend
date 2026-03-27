import os
import glob
import logging
from PIL import ImageFont
import ffmpeg

from src.config import config
from src.utils.transform import calculate_bbox_position, hex_to_ffmpeg_color
from src.logger import get_logger

class TextOverlayService:
    """
    [자막 렌더링 서비스]
    VideoEngine에서 분리된 텍스트 처리 전담 컴포넌트입니다.
    - 텍스트 줄바꿈 계산 (Pillow)
    - 폰트 로드
    - FFmpeg drawtext 필터 적용
    """

    def __init__(self, canvas_w: int = 1080, canvas_h: int = 1920):
        self.logger = get_logger(__name__)
        self.canvas_w = canvas_w
        self.canvas_h = canvas_h

    def apply(self, stream, text_obj):
        """
        [자막 오버레이 적용]
        스트림에 drawtext 필터를 입혀 반환합니다.
        """
        if not text_obj or not text_obj.visible:
            return stream

        # 1. 텍스트 정규화 (윈도우 개행 제거 및 커스텀 마커 치환)
        raw_content = text_obj.content.replace('\r', '').replace('|||', '\n')
        
        # 2. 크기 및 정렬 계산 (프론트엔드 좌표계와 동기화)
        scale_x = float(text_obj.transform.scaleX) if text_obj.transform.scaleX > 0 else 1.0
        
        box_w_raw = float(text_obj.transform.width)
        box_w = box_w_raw if box_w_raw > 1.0 else self.canvas_w
        box_h_raw = float(text_obj.transform.height)
        box_h = box_h_raw if box_h_raw > 1.0 else 0.0

        # 실효 폰트 크기 계산 (FFmpeg는 픽셀 단위로 렌더링하므로 스케일 적용 필요)
        original_font_size = text_obj.font.size
        effective_font_size = int(original_font_size * scale_x)
        
        font_path = self._get_font_path(getattr(text_obj.font, 'family', 'NanumGothicBold'))
        
        # 3. 텍스트 줄바꿈 (Pillow 사용)
        # [Frontend Sync] 프론트엔드는 overflow: break-word를 사용하며 박스 너비를 엄격하게 지킴
        # 따라서 1.05배 여유를 두지 않고 box_w를 그대로 사용해야 함
        max_width = box_w if box_w_raw > 1.0 else self.canvas_w
        content = self._wrap_text(raw_content, font_path, effective_font_size, max_width)
        
        # 4. 좌표 계산식 생성
        line_spacing = effective_font_size * 0.2
        raw_x, raw_y = calculate_bbox_position(
            text_obj.transform.model_dump(),
            fallback_width=self.canvas_w,
            fallback_height=0.0,
        )
        
        # [Defensive] transform.py의 fallback이 동작하지 않을 경우를 대비해 수동 보정
        # box_w_raw가 0이면(Canvas Mode) box_w는 1080임.
        # 이때 raw_x는 반드시 x - (1080 * anchor) 여야 함.
        if box_w_raw <= 1.0:
             # transform 정보 직접 사용
             tx = float(text_obj.transform.x)
             tsx = float(text_obj.transform.scaleX) if text_obj.transform.scaleX > 0 else 1.0
             tax = 0.5
             if text_obj.transform.anchor:
                 tax = float(text_obj.transform.anchor.x)
             
             # box_w(1080)를 기준으로 재계산
             raw_x = tx - (box_w * tsx * tax)

        val_lower = text_obj.alignment.lower()
        
        # X 좌표 계산 (정렬 기준)
        # transform.py에서 width=0일 경우 1080으로 보정하여 raw_x(=0)를 반환하므로,
        # 일반적인 박스 내부 정렬 수식을 그대로 사용하면 됩니다.
        
        if 'right' in val_lower:
            text_align_flag = 'R'
            x_expr = f"{raw_x} + {box_w} - text_w"
                 
        elif 'left' in val_lower:
            text_align_flag = 'L'
            x_expr = f"{raw_x}"
            
        else:
            # 중앙 정렬 (Default)
            text_align_flag = 'C'
            x_expr = f"{raw_x} + ({box_w} - text_w) / 2"

        # Y 좌표 계산
        line_count = len(content.split('\n'))
        total_text_height = line_count * effective_font_size * 1.25 
        
        # [Frontend Sync] 프론트엔드(useSubtitleRenderer.ts)는 항상 Middle(Center) 정렬을 사용함
        # 공식: textY = boxY + (boxH - textHeight) / 2
        # 따라서 기존의 조건부 로직(Top/Center 혼용)을 제거하고 단일 로직으로 통일
        
        if box_h > 1.0:
            # 박스 높이가 있는 경우: 박스 내부 수직 중앙 정렬
            y_expr = f"{raw_y} + ({box_h} - {total_text_height}) / 2"
        else:
            # 박스 높이가 없는 경우(0 or 1): 기준점(raw_y)을 중심으로 텍스트 배치
            y_expr = f"{raw_y} - ({total_text_height} / 2)"

        # 5. Drawtext 필터 파라미터 구성
        drawtext_args = {
            'text': content,
            'fontfile': font_path,
            'fontsize': effective_font_size,
            'fontcolor': hex_to_ffmpeg_color(text_obj.color),
            'x': x_expr,
            'y': y_expr,
            'alpha': '1',
            'line_spacing': line_spacing,
            'fix_bounds': True,
            'text_align': text_align_flag
        }
        
        if hasattr(text_obj, 'stroke') and text_obj.stroke.enabled:
            drawtext_args['borderw'] = text_obj.stroke.width
            drawtext_args['bordercolor'] = hex_to_ffmpeg_color(text_obj.stroke.color)
            
        if text_obj.decoration and (text_obj.decoration.underline or text_obj.decoration.italic):
             self.logger.warning(f"⚠️ [Text] 미지원 서식(밑줄/기울임)이 감지되었습니다: {text_obj.decoration}")

        return stream.drawtext(**drawtext_args)

    def _wrap_text(self, text: str, font_path: str, font_size: int, max_width: float) -> str:
        """
        [텍스트 줄바꿈 처리]
        Pillow 라이브러리를 사용하여 실제 렌더링될 폰트의 픽셀 폭을 측정하고,
        주어진 최대 너비(max_width)를 넘지 않도록 줄바꿈을 수행합니다.
        """
        try:
            font = ImageFont.truetype(font_path, font_size)
        except Exception as e:
            self.logger.warning(f"⚠️ [TextWrap] 폰트 로드 실패: {font_path}, 나눔고딕으로 대체합니다. ({e})")
            try:
                font = ImageFont.truetype("/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf", font_size)
            except:
                font = ImageFont.load_default()

        wrapped_lines = []
        
        for line in text.split('\n'):
            words = line.split(' ')
            current_line = []
            current_width = 0
            
            # 첫 번째 단어 처리
            if words:
                first_word = words[0]
                if first_word:
                    current_line.append(first_word)
                    current_width = font.getlength(first_word)
            
            for word in words[1:]:
                if not word: continue
                
                word_width = font.getlength(word)
                space_width = font.getlength(" ")
                new_width = current_width + space_width + word_width
                
                if new_width <= max_width:
                    current_line.append(word)
                    current_width = new_width
                else:
                    wrapped_lines.append(" ".join(current_line))
                    current_line = [word]
                    current_width = word_width
            
            if current_line:
                wrapped_lines.append(" ".join(current_line))
            elif not line:
                wrapped_lines.append("")
                
        return '\n'.join(wrapped_lines)

    def _get_font_path(self, font_family: str) -> str:
        base_path = getattr(config, 'DEFAULT_FONT_PATH', '/usr/share/fonts/truetype/custom')
        font_dir = os.path.join(base_path, font_family)
        # otf, ttf 모두 검색
        font_files = glob.glob(f"{font_dir}/*.ttf") + glob.glob(f"{font_dir}/*.otf")
        
        if font_files and os.path.exists(font_files[0]):
            return font_files[0].replace(':', '\\:').replace('\\', '/')
        return "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf"
