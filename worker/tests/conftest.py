
import pytest
import os
from unittest.mock import MagicMock

@pytest.fixture(scope="session", autouse=True)
def mock_env_vars():
    """
    [Fixture: 환경변수 Mocking]
    Config 초기화 시 필수 환경변수가 없어서 실패하는 것을 방지합니다.
    """
    os.environ['GOOGLE_API_KEY'] = 'mock_google_key'
    os.environ['supbase_url'] = 'https://mock.supabase.co' # Typo intentional to match field alias capability check if needed, but config uses aliases. let's stick to env vars that match aliased fields or fields. 
    # Config uses aliases: AMQP_URL -> BROKER_URL
    os.environ['AMQP_URL'] = 'amqp://guest:guest@localhost:5672//'
    os.environ['SUPABASE_URL'] = 'https://mock.supabase.co'
    os.environ['SUPABASE_KEY'] = 'mock_supabase_key'
    
    # Optional defaults are already handled in Config class, but setting explicit ones for safety
    os.environ['RABBITMQ_EXCHANGE_NAME'] = 'test.exchange'
    
    yield
    
    # Teardown is not strictly necessary for session scoped env vars in this context 
    # as they don't persist beyond the process, but good practice.
