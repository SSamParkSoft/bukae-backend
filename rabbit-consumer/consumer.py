import pika
import json
import os
import requests
import logging
import time
from celery import Celery
from dotenv import load_dotenv
from kombu import Queue
from functools import partial # 콜백에 인자를 넘기기 위해 사용

# --- 로깅 설정 (운영 환경 표준) ---
logging.basicConfig(
    level=logging.INFO,
    format='%(asctime)s - %(name)s - %(levelname)s - %(message)s'
)
logger = logging.getLogger(__name__)

# .env 파일 로드
dotenv_path = os.path.join(os.path.dirname(__file__), '..', '.env')
load_dotenv(dotenv_path=dotenv_path)

# --- 환경 변수 로드 ---
AMQP_URL = os.getenv('AMQP_URL')
API_SERVER_URL = os.getenv('API_SERVER_URL', 'http://localhost:8080')
SPRING_IN_QUEUE = os.getenv('SPRING_IN_QUEUE', 'spring_in')

if not AMQP_URL:
    logger.error("AMQP_URL 환경 변수가 설정되지 않았습니다.")
    raise ValueError("AMQP_URL 환경 변수가 설정되지 않았습니다.")

# --- Celery 설정 ---
celery_app = Celery('bridge', broker=AMQP_URL)
celery_app.conf.task_queues = (
    Queue('pipeline', routing_key='pipeline.#', queue_arguments={'x-queue-type': 'quorum'}),
    Queue('media_tasks', routing_key='media.#', queue_arguments={'x-queue-type': 'quorum'}),
    Queue('ai_tasks', routing_key='ai.#', queue_arguments={'x-queue-type': 'quorum'}),
)

def callback(ch, method, properties, body, connection):
    """
    메시지 수신 시 호출될 콜백 함수
    connection 인자를 받아 Heartbeat를 유지하며 대기할 수 있음
    """
    try:
        logger.info(f" [x] 메시지 수신: {body.decode()}")
        
        # 1. 메시지 파싱
        data = json.loads(body)
        job_id = data.get('jobId')

        if not job_id:
            logger.warning(" [!] 메시지에 jobId가 없습니다. 건너뜁니다 (ACK 처리).")
            ch.basic_ack(delivery_tag=method.delivery_tag)
            return

        # 2. API 서버 상태 업데이트 (재시도 로직 포함)
        api_updated = False
        for attempt in range(5):
            try:
                # timeout 설정 필수 (서버가 응답 없을 때 무한 대기 방지)
                response = requests.patch(
                    f"{API_SERVER_URL}/api/v1/studio/jobs/{job_id}/status",
                    json={"status": "PROCESSING"},
                    timeout=5 
                )
                response.raise_for_status()
                logger.info(f" [+] 작업 {job_id} 상태를 PROCESSING으로 업데이트했습니다.")
                api_updated = True
                break
            except requests.exceptions.RequestException as e:
                logger.warning(f" [!] API 상태 업데이트 실패 ({attempt+1}/5회 시도): {e}")
                if attempt < 4:
                    # [핵심] time.sleep 대신 connection.sleep 사용
                    # 대기하는 동안 RabbitMQ Heartbeat 프레임을 전송하여 연결 끊김 방지
                    connection.sleep(2)

        if not api_updated:
            logger.error(f" [!] 작업 {job_id} 상태 업데이트 실패. 작업을 계속 진행합니다.")
            # API 서버가 죽었더라도, 사용자를 위해 영상 생성은 진행하는 것이 좋음.
            # 만약 엄격한 정합성이 필요하면 여기서 raise Exception을 해서 NACK 처리해야 함.

        # 3. Celery 태스크 전송
        celery_app.send_task(
            'app.tasks.pipeline_task.start_pipeline',
            args=[data], # StudioTaskMessage 전체를 넘김
            queue='pipeline'
        )
        logger.info(f" [+] 작업 {job_id}을(를) 'pipeline' 큐로 전송했습니다.")

        # 4. 처리 완료 ACK
        ch.basic_ack(delivery_tag=method.delivery_tag)

    except json.JSONDecodeError:
        logger.error(" [!] JSON 파싱 실패. 메시지를 폐기합니다.")
        ch.basic_ack(delivery_tag=method.delivery_tag)
    except Exception as e:
        logger.error(f" [!] 예상치 못한 오류 발생: {e}")
        # 예기치 못한 에러 시 NACK 처리 (Requeue=False하여 DLQ로 보냄)
        ch.basic_nack(delivery_tag=method.delivery_tag, requeue=False)

def main():
    """RabbitMQ 연결 및 소비 시작"""
    connection = None
    
    # RabbitMQ 연결 재시도 루프
    while not connection:
        try:
            logger.info(" [*] RabbitMQ 연결 시도 중...")
            connection = pika.BlockingConnection(pika.URLParameters(AMQP_URL))
            logger.info(" [+] RabbitMQ 연결 성공.")
        except pika.exceptions.AMQPConnectionError:
            logger.warning(" [!] 연결 실패. 5초 후 재시도합니다...")
            time.sleep(5) # 연결 전이므로 time.sleep 사용 가능

    channel = connection.channel()

    # --- DLX (Dead Letter Exchange) 안전 장치 선언 ---
    # Spring Boot보다 Consumer가 먼저 뜰 경우를 대비해 여기서도 선언
    dlx_name = 'bukae.dlx'
    dlq_name = 'spring_in.dlq'
    
    channel.exchange_declare(exchange=dlx_name, exchange_type='topic', durable=True)
    channel.queue_declare(queue=dlq_name, durable=True, arguments={'x-queue-type': 'quorum'})
    channel.queue_bind(exchange=dlx_name, queue=dlq_name, routing_key=dlq_name)

    # --- 메인 큐 선언 ---
    queue_args = {
        'x-dead-letter-exchange': dlx_name,
        'x-dead-letter-routing-key': dlq_name,
        'x-queue-type': 'quorum' # RabbitMQ 4.0 필수
    }
    channel.queue_declare(queue=SPRING_IN_QUEUE, durable=True, arguments=queue_args)

    # QoS 설정 (한 번에 하나씩 처리)
    channel.basic_qos(prefetch_count=1)

    # partial을 사용하여 connection 객체를 callback에 전달
    on_message_callback = partial(callback, connection=connection)

    channel.basic_consume(queue=SPRING_IN_QUEUE, on_message_callback=on_message_callback)

    logger.info(f" [*] '{SPRING_IN_QUEUE}' 큐에서 메시지 대기 중. 종료하려면 CTRL+C를 누르세요.")
    try:
        channel.start_consuming()
    except KeyboardInterrupt:
        logger.info("사용자에 의해 중단됨")
        channel.stop_consuming()
    finally:
        if connection and not connection.is_closed:
            connection.close()
        logger.info("RabbitMQ 연결 종료됨.")

if __name__ == '__main__':
    main()