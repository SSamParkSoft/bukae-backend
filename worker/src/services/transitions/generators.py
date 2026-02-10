
import ffmpeg
import random

class TransitionGenerators:
    """
    각 전환 효과에 필요한 FFmpeg 필터 체인을 생성하는 static method 모음.
    ffmpeg-python 노드 객체를 직접 반환하여 Composer에서 바로 사용할 수 있도록 함.
    """

    @staticmethod
    def apply_rotate(stream_a, stream_b, duration, offset):
        """
        회전 (Spin) 효과
        Frontend: -360도 -> 0도 (Spin In)
        
        Logic:
        Stream B(Next)가 -360도에서 0도로 회전하며 페이드 인.
        Stream A(Prev)는 그대로 유지 (Overlay의 바탕).
        Overlay는 offset부터 offset+duration 동안만 활성화.
        """
        p = f"(t-{offset})/{duration}"
        
        # 1. Stream B 전처리: 포맷 변환 -> 회전 -> 페이드 인
        # rotate angle: -2*PI * (1-p)
        # ow, oh='iw','ih'로 설정하여 크기 유지. c='none'으로 배경 투명.
        rotated_b = (
            stream_b
            .filter('format', 'rgba')
            .filter('rotate', angle=f'-2*PI*(1-({p}))', c='none', ow='iw', oh='ih')
            .filter('fade', t='in', st=offset, d=duration, alpha=1)
        )
        
        # 2. Overlay
        # enable='between(...)'
        return ffmpeg.overlay(stream_a, rotated_b, x=0, y=0, enable=f'between(t,{offset},{offset+duration})')

    @staticmethod
    def apply_glitch(stream_a, stream_b, duration, offset):
        """
        글리치 (Shake) 효과
        Frontend: x, y 좌표 랜덤 진동
        Logic: Overlay 좌표(x, y)에 sin/cos 기반의 난수성 진동 적용.
        """
        # Stream B: 페이드 인만 적용
        faded_b = (
            stream_b
            .filter('format', 'rgba')
            .filter('fade', t='in', st=offset, d=duration, alpha=1)
        )
        
        # Shake Expressions
        # 20px 정도의 진폭으로 빠르게 진동
        shake_x = "sin((t)*100)*20" 
        shake_y = "cos((t)*113)*20"
        
        return ffmpeg.overlay(
            stream_a, 
            faded_b, 
            x=shake_x, 
            y=shake_y, 
            enable=f'between(t,{offset},{offset+duration})'
        )

    @staticmethod
    def apply_blur(stream_a, stream_b, duration, offset):
        """
        블러 (Gaussian Blur) 효과
        Frontend: Blur 30 -> 0 (Blur In)
        Logic: Stream B에 gblur 적용 (sigma 애니메이션) 후 페이드 인.
        """
        p = f"(t-{offset})/{duration}"
        sigma_expr = f"30*(1-({p}))"
        
        # Stream B: gblur -> Fade In
        # gblur의 enable도 설정하여 트랜지션 구간 외 불필요한 연산 방지
        blurred_b = (
            stream_b
            .filter('format', 'rgba')
            .filter('gblur', sigma=sigma_expr, steps=2, enable=f'between(t,{offset},{offset+duration})')
            .filter('fade', t='in', st=offset, d=duration, alpha=1)
        )
        
        return ffmpeg.overlay(
            stream_a, 
            blurred_b, 
            x=0, 
            y=0, 
            enable=f'between(t,{offset},{offset+duration})'
        )

    @staticmethod
    def apply_zoom_out(stream_a, stream_b, duration, offset):
        """
        Zoom Out 효과
        Frontend: Scale 1.5 -> 1.0
        Logic: Stream B Scale 1.5 -> 1.0 애니메이션, Overlay Center.
        """
        p = f"(t-{offset})/{duration}"
        scale_expr = f"1.5-0.5*({p})"
        
        # Stream B: Scale -> Fade In
        # scale 필터는 eval='frame' 필수
        scaled_b = (
            stream_b
            .filter('format', 'rgba')
            .filter('scale', w=f'iw*({scale_expr})', h='-1', eval='frame')
            .filter('fade', t='in', st=offset, d=duration, alpha=1)
        )
        
        # Overlay Center Align
        # x=(main_w-overlay_w)/2
        return ffmpeg.overlay(
            stream_a, 
            scaled_b, 
            x='(main_w-overlay_w)/2', 
            y='(main_h-overlay_h)/2', 
            enable=f'between(t,{offset},{offset+duration})'
        )
