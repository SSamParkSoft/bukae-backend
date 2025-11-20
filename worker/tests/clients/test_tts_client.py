import pytest
from app.clients.tts_client import _build_atempo_filter

# pytest.mark.parametrize를 사용하여 여러 테스트 케이스를 효율적으로 실행
@pytest.mark.parametrize("speed, expected", [
    (1.0, "atempo=1.000000"),
    (1.5, "atempo=1.500000"),
    (2.0, "atempo=2.000000"),
    (0.5, "atempo=0.500000"),
    (4.0, "atempo=2.0,atempo=2.000000"),
    (3.0, "atempo=2.0,atempo=1.500000"),
    (8.0, "atempo=2.0,atempo=2.0,atempo=2.000000"),
    (0.8, "atempo=0.800000"),
])
def test_build_atempo_filter_valid_speeds(speed, expected):
    """
    _build_atempo_filter 함수가 유효한 속도에 대해 올바른 ffmpeg 필터 문자열을 생성하는지 테스트합니다.
    - 0.5 ~ 2.0 범위 내의 속도
    - 2.0을 초과하는 속도 (atempo 필터 체인)
    """
    assert _build_atempo_filter(speed) == expected

@pytest.mark.parametrize("invalid_speed", [0, -1.0, 0.49])
def test_build_atempo_filter_invalid_speeds(invalid_speed):
    """
    _build_atempo_filter 함수가 유효하지 않은 속도(0 이하 또는 0.5 미만)에 대해 ValueError를 발생시키는지 테스트합니다.
    """
    with pytest.raises(ValueError):
        _build_atempo_filter(invalid_speed)

def test_build_atempo_filter_precision():
    """
    _build_atempo_filter가 소수점 속도를 올바르게 처리하는지 테스트합니다.
    """
    assert _build_atempo_filter(1.2345678) == "atempo=1.234568"
