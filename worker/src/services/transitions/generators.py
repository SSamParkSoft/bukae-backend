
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
        Frontend: 0도 -> 360도 (Clockwise Spin In)
        
        Logic:
        Stream B(Next)가 0도에서 360도로 회전하며 페이드 인.
        Stream A(Prev)는 그대로 유지.
        """
        # PTS Shift: Next Scene을 offset 시점에 맞춤
        stream_b = stream_b.setpts(f'PTS-STARTPTS+{offset}/TB')
        
        p = f"(t-{offset})/{duration}"
        
        # 1. Stream B 전처리: 포맷 변환 -> 회전 -> 페이드 인
        # rotate angle: 2*PI * p (0 -> 360도)
        # ow, oh='iw','ih'로 설정하여 크기 유지. c='none'으로 배경 투명.
        rotated_b = (
            stream_b
            .filter('format', 'rgba')
            .filter('rotate', angle=f'2*PI*({p})', c='none', ow='iw', oh='ih')
            .filter('fade', t='in', st=offset, d=duration, alpha=1)
        )
        
        # 2. Overlay
        return ffmpeg.overlay(stream_a, rotated_b, x=0, y=0)

    @staticmethod
    def apply_glitch(stream_a, stream_b, duration, offset):
        """
        글리치 (Shake) 효과
        Frontend: x, y 좌표 랜덤 진동
        Logic: Overlay 좌표(x, y)에 sin/cos 기반의 난수성 진동 적용.
        """
        # PTS Shift
        stream_b = stream_b.setpts(f'PTS-STARTPTS+{offset}/TB')
        
        p = f"(t-{offset})/{duration}"
        
        # Stream B: 페이드 인만 적용
        faded_b = (
            stream_b
            .filter('format', 'rgba')
            .filter('fade', t='in', st=offset, d=duration, alpha=1)
        )
        
        # Shake Expressions
        # 상대 시간 p를 사용하여 일정한 진동 패턴 보장
        # sin(p * 10 * PI)
        shake_x = f"if(between(t,{offset},{offset+duration}), sin({p}*10*PI)*20, 0)"
        shake_y = f"if(between(t,{offset},{offset+duration}), cos({p}*11*PI)*20, 0)"
        
        return ffmpeg.overlay(
            stream_a, 
            faded_b, 
            x=shake_x, 
            y=shake_y
        )

    @staticmethod
    def apply_blur(stream_a, stream_b, duration, offset):
        """
        Blur Transition:
        - Stream B (Clean) fades in over Stream B (Blurred)
        - The result fades in over Stream A
        This simulates "Blur -> Clear" without needing dynamic sigma expressions.
        """
        # PTS Shift
        stream_b = stream_b.setpts(f'PTS-STARTPTS+{offset}/TB')
        
        # Split stream_b into two branches
        split_node = stream_b.split()
        stream_b_blur = split_node[0]
        stream_b_clean = split_node[1]
        
        # 1. Background: Static Blurred B
        # sigma=30 (Strong Blur)
        blurred_b = (
            stream_b_blur
            .filter('format', 'rgba')
            .filter('gblur', sigma=30, steps=2)
        )

        # 2. Foreground: Clean B (Fading In)
        # Blur -> Clean 전환을 위한 이중 오버레이용 페이드 (내부 믹싱)
        clean_b_fading = (
            stream_b_clean
            .filter('format', 'rgba')
            .filter('fade', t='in', st=offset, d=duration, alpha=1)
        )

        # 3. Composite: Clean B over Blurred B
        # Result: Starts Blurry -> Ends Clear (Opaque B)
        composite_b = ffmpeg.overlay(
            blurred_b, 
            clean_b_fading, 
            x=0, 
            y=0
        )

        # 4. Final: Composite B fades in over Stream A
        # Result: Stream A -> Composite B
        final_b = (
            composite_b
            .filter('fade', t='in', st=offset, d=duration, alpha=1)
        )

        return ffmpeg.overlay(
            stream_a, 
            final_b, 
            x=0, 
            y=0
        )

    @staticmethod
    def apply_zoom_out(stream_a, stream_b, duration, offset):
        """
        Zoom Out 효과
        Logic: Stream B Scale 1.5 -> 1.0 (Close-up -> Full Shot)
        """
        # PTS Shift
        stream_b = stream_b.setpts(f'PTS-STARTPTS+{offset}/TB')
        
        p = f"(t-{offset})/{duration}"
        
        # Scale: 1.5 -> 1.0
        # Transition 이후에는 1.0으로 고정
        scale_expr = f"if(lte(t,{offset+duration}), 1.5-0.5*({p}), 1.0)"
        
        # Stream B: Scale -> Fade In
        scaled_b = (
            stream_b
            .filter('format', 'rgba')
            .filter('scale', w=f'iw*({scale_expr})', h='-1', eval='frame')
            .filter('fade', t='in', st=offset, d=duration, alpha=1)
        )
        
        return ffmpeg.overlay(
            stream_a, 
            scaled_b, 
            x='(main_w-overlay_w)/2', 
            y='(main_h-overlay_h)/2'
        )
