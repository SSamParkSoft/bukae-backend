import logging
from celery import shared_task
from ..crawling_service import crawl_product_info
from ..llm_service import generate_script
from ..api_client import update_script

logger = logging.getLogger(__name__)

# 상품 URL을 받아 스크립트를 생성하는 Celery 작업입니다.
@shared_task(bind=True, name="app.tasks.generate_script_task")
def generate_script_task(self, script_id: str, product_url: str):
    logger.info(f"📜 스크립트 생성 시작: script_id={script_id}, url={product_url}")

    try:
        # 1. 상태 업데이트: PROCESSING
        update_script(script_id, status="PROCESSING")

        # 2. 상품 정보 크롤링
        logger.info(f"Crawling product info from {product_url}")
        product_info = crawl_product_info(product_url)
        if product_info.get("error"):
            raise Exception(f"Crawling failed: {product_info.get('error')}")

        # 3. LLM을 이용한 스크립트 생성
        logger.info("Generating script with LLM...")
        generated_text = generate_script(product_info)

        # 4. 상태 업데이트: COMPLETED
        logger.info("Script generation completed. Updating status to COMPLETED.")
        update_script(script_id, status="COMPLETED", script_text=generated_text)

        logger.info(f"✅ 스크립트 생성 성공: script_id={script_id}")
        return {"status": "SUCCESS", "script_id": script_id}

    except Exception as e:
        logger.error(f"❌ 스크립트 생성 중 오류 발생: {e}", exc_info=True)
        # 5. 에러 발생 시 상태 업데이트: FAILED
        update_script(script_id, status="FAILED", script_text=str(e))
        raise
