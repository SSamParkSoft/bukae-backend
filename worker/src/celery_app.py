from celery import Celery
from kombu import Queue, Exchange
from src.config import config

# 1. Celery 앱 초기화
app = Celery('bukae_worker', broker=config.BROKER_URL, include=['src.tasks'])

# 2. Exchange 정의 (Java의 appExchange와 동일하게)
# type='topic', durable=True
studio_exchange = Exchange(config.EXCHANGE_NAME, type='topic', durable=True)

# 3. Queue 정의 (Java의 workQueue와 동일하게)
# Java에서 이미 Quorum 및 DLX 설정을 했으므로, 여기서는 이름과 라우팅 키만 맞춰도 됨.
# 하지만 Python이 먼저 뜰 경우를 대비해 arguments도 맞춰주는 것이 안전함.
# [수정 후 - 현업 실무급 반영]
work_queue_args = {
    "x-queue-type": "quorum",
    "x-dead-letter-exchange": "studio.dlx",
    "x-dead-letter-routing-key": f"{config.WORK_QUEUE_NAME}.dlq",
    "x-delivery-limit": 5
}
app.conf.update(
    # [Serialization] Java와 통신하므로 JSON 필수
    task_serializer='json',
    accept_content=['json'],  
    result_serializer='json',
    
    task_reject_on_worker_lost=True,
    # [Timezone]
    timezone='Asia/Seoul',
    enable_utc=True,

    # [Queue] ★ 핵심: Java가 보내는 큐(studio.work.queue)를 리스닝하도록 설정
    task_queues=[
        Queue(
            name=config.WORK_QUEUE_NAME,
            exchange=studio_exchange,
            routing_key=config.WORK_ROUTING_KEY,
            queue_arguments=work_queue_args
        )
    ],
    
    # [Routing] 작업 함수(tasks.process_video)가 어느 큐에서 소비될지 명시
    # (사실 task_queues에 하나만 있으면 기본값으로 잡히지만 명시가 안전)
    task_routes={
        'tasks.process_video': {
            'queue': config.WORK_QUEUE_NAME,
            'exchange': config.EXCHANGE_NAME,
            'routing_key': config.WORK_ROUTING_KEY,
        }
    },
    worker_concurrency=2,

    # [Prefetch] 영상 처리는 무거우므로 한 번에 하나씩만 가져감
    worker_prefetch_multiplier=1,
    
    # [Ack] 작업이 완전히 끝나야 큐에서 제거 (안전장치)
    task_acks_late=True,
)

if __name__ == '__main__':
    app.start()