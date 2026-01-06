
import pytest
from pathlib import Path
from PIL import Image
from src.services.asset_manager import AssetManager

class TestAssetManager:
    @pytest.fixture
    def asset_mgr(self, tmp_path):
        """Temp dir을 사용하는 AssetManager 인스턴스"""
        # Config TEMP_DIR Mocking은 conftest.py에서 환경변수로 처리됨
        # 하지만 AssetManager 내부에서 Path(config.TEMP_DIR)을 사용하므로,
        # 테스트 격리를 위해 인스턴스 생성 후 work_dir을 tmp_path로 교체
        mgr = AssetManager("test_task_id")
        mgr.work_dir = tmp_path
        mgr.images_dir = tmp_path / "images"
        mgr.images_dir.mkdir(parents=True, exist_ok=True)
        return mgr

    def test_optimize_transparent_image(self, asset_mgr):
        """[Alpha-Preserve] 투명 PNG 최적화 시 투명도 유지 여부 테스트"""
        # 1. 고해상도 RGBA 이미지 생성 (2000x2000, 붉은색 반투명)
        src_path = asset_mgr.images_dir / "test_rgba.png"
        img = Image.new('RGBA', (2000, 2000), (255, 0, 0, 128))
        img.save(src_path)

        # 2. 최적화 실행
        result_path = asset_mgr._optimize_image(src_path)
        
        # 3. 검증
        assert str(result_path).endswith(".opt.png"), "투명 이미지는 .png로 저장되어야 함"
        
        with Image.open(result_path) as res_img:
            assert res_img.mode == "RGBA", "이미지 모드는 RGBA여야 함"
            assert res_img.width <= 1920, "너비가 1920 이하로 리사이징 되어야 함"
            assert res_img.height <= 1920, "높이가 1920 이하로 리사이징 되어야 함"

    def test_optimize_opaque_image(self, asset_mgr):
        """[Standard] 불투명 이미지 최적화 시 JPG 변환 테스트"""
        # 1. 고해상도 RGB 이미지 생성 (2000x2000)
        src_path = asset_mgr.images_dir / "test_rgb.jpg"
        img = Image.new('RGB', (2000, 2000), (0, 255, 0))
        img.save(src_path)

        # 2. 최적화 실행
        result_path = asset_mgr._optimize_image(src_path)
        
        # 3. 검증
        assert str(result_path).endswith(".opt.jpg"), "불투명 이미지는 .jpg로 저장되어야 함"
        
        with Image.open(result_path) as res_img:
            assert res_img.mode == "RGB", "이미지 모드는 RGB여야 함"
            assert res_img.width <= 1920
