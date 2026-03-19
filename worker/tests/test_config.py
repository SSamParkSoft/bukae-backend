from src.config import Config


class TestConfig:
    def test_gpu_allowed_ids_should_parse_csv_string(self):
        config = Config(
            AMQP_URL="amqp://guest:guest@localhost:5672//",
            SUPABASE_URL="https://mock.supabase.co",
            SUPABASE_KEY="mock_supabase_key",
            GPU_ALLOWED_IDS="4,5,6,7",
        )

        assert config.GPU_ALLOWED_IDS == [4, 5, 6, 7]
        assert config.GPU_DEVICE_COUNT == 4

    def test_broker_url_should_be_built_from_discrete_rabbitmq_settings(self):
        config = Config(
            AMQP_URL="",
            RABBITMQ_HOST="mq.internal",
            RABBITMQ_PORT=5672,
            RABBITMQ_DEFAULT_USER="worker",
            RABBITMQ_DEFAULT_PASS="secret",
            RABBITMQ_VIRTUAL_HOST="/celery",
            SUPABASE_URL="https://mock.supabase.co",
            SUPABASE_KEY="mock_supabase_key",
        )

        assert config.BROKER_URL == "amqp://worker:secret@mq.internal:5672/celery"

    def test_broker_url_should_encode_root_vhost_when_using_discrete_settings(self):
        config = Config(
            AMQP_URL="",
            RABBITMQ_HOST="mq.internal",
            RABBITMQ_DEFAULT_USER="worker",
            RABBITMQ_DEFAULT_PASS="secret",
            RABBITMQ_VIRTUAL_HOST="/",
            SUPABASE_URL="https://mock.supabase.co",
            SUPABASE_KEY="mock_supabase_key",
        )

        assert config.BROKER_URL == "amqp://worker:secret@mq.internal:5672/%2F"

    def test_gpu_allowed_ids_should_parse_json_array_string(self):
        config = Config(
            AMQP_URL="amqp://guest:guest@localhost:5672//",
            SUPABASE_URL="https://mock.supabase.co",
            SUPABASE_KEY="mock_supabase_key",
            GPU_ALLOWED_IDS="[4, 5, 6, 7]",
        )

        assert config.GPU_ALLOWED_IDS == [4, 5, 6, 7]
        assert config.GPU_DEVICE_COUNT == 4
