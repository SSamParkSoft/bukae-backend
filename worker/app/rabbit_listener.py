import os
import json
import logging
import pika
import time
from dotenv import load_dotenv

from app.celery import celery_app

logging.basicConfig(level=logging.INFO, format='%(asctime)s - %(name)s - %(levelname)s - %(message)s')
logger = logging.getLogger(__name__)

load_dotenv()

amqp_url = os.getenv('AMQP_URL')
if not amqp_url:
    raise ValueError("AMQP_URL 환경 변수가 설정되지 않았습니다.")

params = pika.URLParameters(amqp_url)
connection = None
channel = None

SCRIPT_QUEUE = "script.request"
EDIT_QUEUE = "edit.request"

def ensure_connection():
    global connection, channel
    while True:
        try:
            connection = pika.BlockingConnection(params)
            channel = connection.channel()
            # 공정 분배를 위한 QoS (global=False가 최신 표준)
            channel.basic_qos(prefetch_count=1, global_qos=False)
            logger.info("✅ RabbitMQ 채널 준비 완료")
            return
        except Exception as e:
            logger.error(f"RabbitMQ 연결 실패: {e}. 5초 후 재시도...")
            time.sleep(5)

def wait_for_queues():
    """
    서버(Spring)가 큐/바인딩을 생성할 때까지 대기합니다.
    passive=True로 존재 여부만 확인합니다.
    """
    global connection, channel
    while True:
        try:
            channel.queue_declare(queue=SCRIPT_QUEUE, passive=True)
            channel.queue_declare(queue=EDIT_QUEUE, passive=True)
            logger.info(f"✅ 큐 존재 확인 완료: {SCRIPT_QUEUE}, {EDIT_QUEUE}")
            return
        except pika.exceptions.ChannelClosedByBroker as e:
            # 큐 미존재 등으로 채널이 닫힌 경우 채널 재생성 후 재시도
            logger.info(f"큐 미존재로 대기 중: {e}. 2초 후 재확인...")
            if connection and connection.is_open:
                # 채널이 닫혔을 수 있으니 새 채널 열기
                channel = connection.channel()
                channel.basic_qos(prefetch_count=1)
            time.sleep(2)
        except Exception as e:
            logger.error(f"큐 존재 확인 중 오류: {e}. 2초 후 재시도...")
            time.sleep(2)

def handle_script(ch, method, properties, body):
    try:
        payload = json.loads(body)
        script_id = payload.get("scriptId")
        product_url = payload.get("productUrl")
        if not script_id or not product_url:
            logger.error("스크립트 메시지에 필수 필드 누락")
            ch.basic_nack(delivery_tag=method.delivery_tag, requeue=False)
            return
        celery_app.send_task('app.tasks.generate_script_task', args=[script_id, product_url])
        logger.info(f"🚀 Celery(generate_script_task) 전송: script_id={script_id}")
        ch.basic_ack(delivery_tag=method.delivery_tag)
    except Exception as e:
        logger.error(f"스크립트 메시지 처리 실패: {e}", exc_info=True)
        ch.basic_nack(delivery_tag=method.delivery_tag, requeue=True)

def handle_edit(ch, method, properties, body):
    try:
        payload = json.loads(body)
        edit_id = payload.get("editId")
        raw_video_url = payload.get("rawVideoUrl")
        product_url = payload.get("productUrl") # productUrl 추가
        if not all([edit_id, raw_video_url, product_url]):
            logger.error("편집 메시지에 필수 필드(editId, rawVideoUrl, productUrl) 누락")
            ch.basic_nack(delivery_tag=method.delivery_tag, requeue=False)
            return
        # product_url을 인자로 추가
        celery_app.send_task('app.tasks.process_edit_job', args=[edit_id, raw_video_url, product_url])
        logger.info(f"🚀 Celery(process_edit_job) 전송: edit_id={edit_id}")
        ch.basic_ack(delivery_tag=method.delivery_tag)
    except Exception as e:
        logger.error(f"편집 메시지 처리 실패: {e}", exc_info=True)
        ch.basic_nack(delivery_tag=method.delivery_tag, requeue=True)

def start_consuming():
    ensure_connection()
    wait_for_queues()
    channel.basic_consume(queue=SCRIPT_QUEUE, on_message_callback=handle_script)
    channel.basic_consume(queue=EDIT_QUEUE, on_message_callback=handle_edit)
    logger.info(f"👂 큐 소비 시작: {SCRIPT_QUEUE}, {EDIT_QUEUE}")
    try:
        channel.start_consuming()
    except KeyboardInterrupt:
        logger.info("중단 신호 수신. 소비 중지.")
    finally:
        if connection and connection.is_open:
            connection.close()

if __name__ == "__main__":
    start_consuming()

