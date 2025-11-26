import pika
import json
import os
import requests
from celery import Celery
import time
from dotenv import load_dotenv
from kombu import Queue  # <--- [필수 추가] 큐 설정을 위해 필요

# .env 파일 로드 (프로젝트 루트에 있을 경우)
dotenv_path = os.path.join(os.path.dirname(__file__), '..', '.env')
load_dotenv(dotenv_path=dotenv_path)

# --- 환경 변수 로드 ---
RABBITMQ_HOST = os.getenv('RABBITMQ_HOST', 'localhost')
API_SERVER_URL = os.getenv('API_SERVER_URL', 'http://localhost:8080')
AMQP_URL = os.getenv('AMQP_URL')
SPRING_IN_QUEUE = os.getenv('SPRING_IN_QUEUE', 'spring_in') # Spring 메시지를 수신할 큐 이름

if not AMQP_URL:
    raise ValueError("AMQP_URL environment variable is not set.")

# Celery 앱 인스턴스 생성 (태스크 전송용)
celery_app = Celery('bridge', broker=AMQP_URL)

# -----------------------------------------------------------
# [중요 수정] RabbitMQ 4.0 대응: Celery 클라이언트 설정 추가
# send_task를 할 때 큐가 Quorum 타입임을 명시해야 에러가 발생하지 않습니다.
# -----------------------------------------------------------
celery_app.conf.task_queues = (
    Queue('pipeline', routing_key='pipeline.#', queue_arguments={'x-queue-type': 'quorum'}),
    Queue('media_tasks', routing_key='media.#', queue_arguments={'x-queue-type': 'quorum'}),
    Queue('ai_tasks', routing_key='ai.#', queue_arguments={'x-queue-type': 'quorum'}),
)
# -----------------------------------------------------------

def callback(ch, method, properties, body):
    """메시지 수신 시 호출될 콜백 함수"""
    print(f" [x] Received message from Spring: {body.decode()}")
    try:
        # 1. Spring 메시지 파싱
        data = json.loads(body)
        job_id = data.get('jobId')

        if not job_id:
            print(" [!] No jobId in message. Acknowledging and skipping.")
            ch.basic_ack(delivery_tag=method.delivery_tag)
            return

        # 2. API 서버에 상태 업데이트 ("PROCESSING")
        # api-server가 완전히 뜨기 전에 요청이 갈 수 있으므로 재시도 로직 추가
        for attempt in range(5):
            try:
                response = requests.patch(
                    f"{API_SERVER_URL}/api/v1/studio/jobs/{job_id}/status",
                    json={"status": "PROCESSING"}
                )
                response.raise_for_status() # 2xx 응답이 아니면 예외 발생
                print(f" [+] Updated job {job_id} status to PROCESSING")
                break # 성공 시 루프 탈출
            except requests.exceptions.RequestException as e:
                print(f" [!] API server request failed (attempt {attempt+1}/5): {e}")
                if attempt < 4:
                    time.sleep(5) # 5초 대기 후 재시도
                else:
                    raise # 5번 모두 실패 시 예외 발생

        # 3. Celery에 파이프라인 시작 태스크 전달
        # 위에서 설정한 큐 정보를 바탕으로 Quorum 타입 큐로 전송됩니다.
        celery_app.send_task(
            'app.tasks.pipeline_task.start_pipeline', # 실행할 태스크 경로
            args=[data],                              # 태스크에 전달할 데이터
            queue='pipeline'                          # 보낼 큐 지정
        )
        print(f" [+] Sent task for job {job_id} to 'pipeline' queue")

        # 메시지 처리 완료 Acknowledgment
        ch.basic_ack(delivery_tag=method.delivery_tag)

    except json.JSONDecodeError as e:
        print(f" [!] JSON decoding failed: {e}")
        ch.basic_ack(delivery_tag=method.delivery_tag) # 잘못된 형식의 메시지는 버림
    except Exception as e:
        print(f" [!] An unexpected error occurred: {e}")
        # 예상치 못한 에러 발생 시 메시지를 nack 처리하여 DLQ로 보내거나 재시도
        ch.basic_nack(delivery_tag=method.delivery_tag, requeue=False)

def main():
    """RabbitMQ에 연결하고 메시지 소비를 시작하는 메인 함수"""
    connection = None
    while not connection:
        try:
            print(" [*] Connecting to RabbitMQ...")
            connection = pika.BlockingConnection(pika.URLParameters(AMQP_URL))
            print(" [+] RabbitMQ connected.")
        except pika.exceptions.AMQPConnectionError:
            print(" [!] RabbitMQ connection failed. Retrying in 5 seconds...")
            time.sleep(5)

    channel = connection.channel()

    # 메시지를 수신할 큐 선언 (api-server와 동일한 설정으로)
    dlx_args = {
        'x-dead-letter-exchange': 'bukae.dlx',
        'x-dead-letter-routing-key': 'spring_in.dlq',
        'x-queue-type': 'quorum'  # RabbitMQ 4.0 호환성을 위해 큐 타입을 quorum으로 명시
    }
    channel.queue_declare(queue=SPRING_IN_QUEUE, durable=True, arguments=dlx_args)

    # Prefetch count 설정 (한 번에 하나의 메시지만 처리)
    channel.basic_qos(prefetch_count=1)

    # 메시지 소비 시작
    channel.basic_consume(queue=SPRING_IN_QUEUE, on_message_callback=callback)

    print(f" [*] Waiting for messages on queue '{SPRING_IN_QUEUE}'. To exit press CTRL+C")
    try:
        channel.start_consuming()
    except KeyboardInterrupt:
        print("Interrupted")
        channel.stop_consuming()
    finally:
        connection.close()
        print("RabbitMQ connection closed.")

if __name__ == '__main__':
    main()