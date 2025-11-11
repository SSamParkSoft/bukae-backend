from playwright.sync_api import sync_playwright
from bs4 import BeautifulSoup
import logging

logger = logging.getLogger(__name__)

# 상품 URL에서 이름, 가격 등 상품 정보를 크롤링합니다.
def crawl_product_info(product_url: str) -> dict:
    logger.info(f"Starting to crawl product info from: {product_url}")
    try:
        with sync_playwright() as p:
            browser = p.chromium.launch()
            page = browser.new_page()
            page.goto(product_url, wait_until='domcontentloaded')
            
            # 페이지의 HTML 내용을 가져옵니다.
            html_content = page.content()
            browser.close()

            soup = BeautifulSoup(html_content, 'html.parser')

            # 쿠팡 상품 페이지의 선택자 (예시)
            # 실제로는 사이트마다, 그리고 구조 변경에 따라 수정 필요
            product_name = soup.select_one('.prod-buy-header__title')
            product_price = soup.select_one('.total-price > strong')

            product_info = {
                'name': product_name.get_text(strip=True) if product_name else "상품명 없음",
                'price': product_price.get_text(strip=True).replace(',', '').replace('원', '') if product_price else "가격 정보 없음",
                'url': product_url
            }
            
            logger.info(f"Successfully crawled product info: {product_info['name']}")
            return product_info

    except Exception as e:
        logger.error(f"Failed to crawl {product_url}: {e}")
        return {
            'name': "크롤링 실패",
            'price': "크롤링 실패",
            'url': product_url,
            'error': str(e)
        }

if __name__ == '__main__':
    # 테스트용 URL
    test_url = "https://www.coupang.com/vp/products/7674805933" # 예시 URL, 실제 동작 여부는 쿠팡의 구조에 따라 다름
    info = crawl_product_info(test_url)
    print(info)
