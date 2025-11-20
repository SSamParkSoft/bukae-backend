import pytest
import os
from app.tasks.ai_tasks import generate_audios

def test_generate_audios_success(mocker):
    """
    generate_audios 태스크가 성공적으로 실행되는 경우를 테스트합니다.
    - tts_generate_audio 함수를 모의(mock)하여 실제 파일이 생성되지 않도록 합니다.
    - 모의 함수가 올바른 인자와 함께 호출되었는지 확인합니다.
    - 태스크가 올바른 'audio_paths'를 포함한 데이터 딕셔너리를 반환하는지 확인합니다.
    """
    # 1. Mock 설정
    # 'app.tasks.ai_tasks.tts_generate_audio' 경로에 있는 함수를 모의 객체로 대체
    mock_tts = mocker.patch('app.tasks.ai_tasks.tts_generate_audio')
    
    # 2. 테스트 데이터 준비
    # tmpdir은 pytest가 제공하는 임시 디렉토리 fixture
    temp_dir = '/tmp/test_job_123'
    initial_data = {
        "job_id": "test_job_123",
        "imageScriptPairs": [
            {"script": "첫 번째 스크립트입니다."},
            {"script": "두 번째 스크립트입니다."},
        ],
        "temp_dir": temp_dir,
    }

    # 3. 테스트할 함수 실행
    result_data = generate_audios(initial_data)

    # 4. 결과 검증
    # 예상되는 audio_paths 리스트
    expected_audio_paths = [
        os.path.join(temp_dir, "audio_0.mp3"),
        os.path.join(temp_dir, "audio_1.mp3"),
    ]
    
    # 반환된 데이터에 audio_paths가 올바르게 포함되었는지 확인
    assert "audio_paths" in result_data
    assert result_data["audio_paths"] == expected_audio_paths

    # tts_generate_audio 모의 함수가 호출된 횟수 확인
    assert mock_tts.call_count == 2

    # 모의 함수가 올바른 인자들로 호출되었는지 확인
    mock_tts.assert_any_call(
        "첫 번째 스크립트입니다.",
        expected_audio_paths[0],
        speed=1.5  # 코드에 하드코딩된 값 (개선 가능)
    )
    mock_tts.assert_any_call(
        "두 번째 스크립트입니다.",
        expected_audio_paths[1],
        speed=1.5
    )
    
    # 상태 업데이트 메시지가 올바르게 설정되었는지 확인
    assert result_data["status_update"] == "슬라이드쇼 영상을 제작 중입니다..."


def test_generate_audios_no_pairs():
    """
    imageScriptPairs가 비어있을 때 ValueError가 발생하는지 테스트합니다.
    """
    initial_data = {
        "job_id": "test_job_456",
        "imageScriptPairs": [],
        "temp_dir": "/tmp/test_job_456",
    }
    
    with pytest.raises(ValueError, match="No image-script pairs provided to generate audio."):
        generate_audios(initial_data)

