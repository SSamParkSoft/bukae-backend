
import pytest
from pydantic import ValidationError
from src.dtos import (
    RenderSettings, 
    Transition, 
    EncodingRequest, 
    VideoJobPayload, 
    AudioWrapper, 
    BgmSettings,
    VoiceSettings,
    Scene,
    ImageLayer,
    Resolution,
    SceneVoice
)

class TestRenderSettings:
    def test_default_values_and_fallback(self):
        """Codec과 Bitrate가 None으로 들어와도 기본값으로 보정되는지 테스트"""
        payload = {
            "resolution": {"width": 1920, "height": 1080},
            "codec": None,
            "bitrate": None
        }
        settings = RenderSettings(**payload)
        
        assert settings.codec == "h264"
        assert settings.bitrate == "8M"
        assert settings.fps == 30 # default check

    def test_playback_speed_validation(self):
        """재생 속도가 0 이하일 때 1.0으로 보정되는지 테스트"""
        payload = {
            "resolution": {"width": 1280, "height": 720},
            "playbackSpeed": -0.5
        }
        settings = RenderSettings(**payload)
        assert settings.playbackSpeed == 1.0

        payload_zero = {
            "resolution": {"width": 1280, "height": 720},
            "playbackSpeed": 0.0
        }
        settings_zero = RenderSettings(**payload_zero)
        assert settings_zero.playbackSpeed == 1.0

    def test_fps_validation(self):
        """fps가 0 이하이거나 비정상이면 기본값 30으로 보정되는지 테스트"""
        payload_zero = {
            "resolution": {"width": 1280, "height": 720},
            "fps": 0
        }
        settings_zero = RenderSettings(**payload_zero)
        assert settings_zero.fps == 30

        payload_invalid = {
            "resolution": {"width": 1280, "height": 720},
            "fps": "bad"
        }
        settings_invalid = RenderSettings(**payload_invalid)
        assert settings_invalid.fps == 30

class TestVideoJobPayload:
    def test_full_payload_parsing(self):
        """전체 JSON 구조가 정상적으로 파싱되는지 통합 테스트"""
        data = {
            "jobType": "VIDEO_GENERATION",
            "encodingRequest": {
                "videoId": "test-video-123",
                "videoTitle": "Test Video",
                "renderSettings": {
                    "resolution": {"width": 1080, "height": 1920}
                },
                "audio": {
                    "bgm": {"enabled": True, "url": "http://test.com/bgm.mp3"},
                    "voice": {"enabled": True, "volume": 0.8}
                },
                "scenes": [
                    {
                        "sceneId": 1,
                        "order": 0,
                        "duration": 5.0,
                        "transition": {"type": "fade"},
                        "image": {
                            "url": "http://test.com/image1.png",
                            "transform": {"x":0, "y":0, "width":100, "height":100, "anchor":{"x":0.5, "y":0.5}}
                        }
                    }
                ]
            }
        }
        
        job = VideoJobPayload(**data)
        assert job.jobType == "VIDEO_GENERATION"
        assert job.encodingRequest.videoId == "test-video-123"
        assert job.encodingRequest.audio.bgm.url == "http://test.com/bgm.mp3"
        assert len(job.encodingRequest.scenes) == 1

    def test_alias_support(self):
        """bgmUrl, voiceUrl 등 Java 측 필드명 Alias가 잘 동작하는지 테스트"""
        data = {
            "jobType": "TEST",
            "encodingRequest": {
                "videoId": "id", "videoTitle": "title",
                "renderSettings": {"resolution": {"width": 100, "height": 100}},
                "audio": {
                    "bgm": {"enabled": True, "bgmUrl": "http://alias.com/bgm"}, # alias usage
                    "voice": {"enabled": False}
                },
                "scenes": []
            }
        }
        job = VideoJobPayload(**data)
        assert job.encodingRequest.audio.bgm.url == "http://alias.com/bgm"
