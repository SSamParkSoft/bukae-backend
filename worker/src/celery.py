import os
from celery import Celery
from kombu import Queue, Exchange

# 1. 환경변수 로드
BROKER_URL = os.getenv('AMQP_URL', 'amqp://guest:guest@rabbitmq:5672/')
SPRING_IN_QUEUE_NAME = os.getenv('SPRING_IN_QUEUE', 'spring_in')

# 2. Celery 앱 초기화
app = Celery('bukae_worker', broker=BROKER_URL, include=['src.tasks'])

# 3. ★ 핵심 설정 (Java와의 호환성)
app.conf.update(
    # [Serialization] Java는 JSON을 보내므로 반드시 JSON으로 설정
    task_serializer='json',
    accept_content=['json'],  
    result_serializer='json',
    
    # [Timezone]
    timezone='Asia/Seoul',
    enable_utc=True,

    # [Queue] Java가 이미 만든 Queue('spring_in')를 명시적으로 바라보게 설정
    task_queues=(
        Queue(SPRING_IN_QUEUE_NAME, routing_key='spring_in'),
    ),
    
    # [Prefetch] 한 번에 하나의 영상만 처리 (영상 처리는 무거우니까)
    worker_prefetch_multiplier=1,
    task_acks_late=True,  # 작업이 완전히 끝나야 큐에서 제거 (안전장치)
)

if __name__ == '__main__':
    app.start()