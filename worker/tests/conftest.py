
import pytest
import os
from unittest.mock import MagicMock

# [Critical Fix] Config 모듈이 임포트되는 시점에 환경변수가 있어야 하므로
# Fixture가 아닌 모듈 레벨에서 즉시 실행되어야 합니다.
os.environ['GOOGLE_API_KEY'] = 'mock_google_key'
os.environ['AMQP_URL'] = 'amqp://guest:guest@localhost:5672//'
os.environ['SUPABASE_URL'] = 'https://mock.supabase.co'
os.environ['SUPABASE_KEY'] = 'mock_supabase_key'
os.environ['RABBITMQ_EXCHANGE_NAME'] = 'test.exchange'
os.environ['TEMP_DIR'] = '/tmp/bukae_test_temp'

@pytest.fixture(scope="session", autouse=True)
def mock_env_vars():
    """
    [Fixture: 환경변수 및 Config 정리]
    필요 시 추가적인 설정을 수행합니다.
    """
    yield
