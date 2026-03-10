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

    def test_gpu_allowed_ids_should_parse_json_array_string(self):
        config = Config(
            AMQP_URL="amqp://guest:guest@localhost:5672//",
            SUPABASE_URL="https://mock.supabase.co",
            SUPABASE_KEY="mock_supabase_key",
            GPU_ALLOWED_IDS="[4, 5, 6, 7]",
        )

        assert config.GPU_ALLOWED_IDS == [4, 5, 6, 7]
        assert config.GPU_DEVICE_COUNT == 4
