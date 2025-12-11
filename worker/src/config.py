import os
from dataclasses import dataclass

@dataclass(frozen=True)
class Config:
    """
    [환경 설정 클래스]
    .env 파일에서 로드된 환경변수들을 Python 객체로 매핑합니다.
    Java(Spring Boot)의 application.properties 설정과 정확히 일치해야 통신이 가능합니다.
    """

    # ==========================================================================
    # 🐰 1. RabbitMQ Connection (접속 정보)
    # ==========================================================================
    # RabbitMQ 서버에 접속하기 위한 URL입니다. (프로토콜://아이디:비번@주소:포트/가상호스트)
    # 기본값: guest/guest 계정으로 rabbitmq 컨테이너의 5672 포트에 접속
    BROKER_URL: str = os.getenv('AMQP_URL', 'amqp://guest:guest@rabbitmq:5672/')

    # ==========================================================================
    # 🔄 2. Exchange (메시지 교환소)
    # ==========================================================================
    # 모든 메시지가 가장 먼저 도착하는 "우체국 허브" 같은 곳입니다.
    # Java와 Python은 이 Exchange 이름을 똑같이 알고 있어야 서로 메시지를 주고받을 수 있습니다.
    # (Java 설정: rabbitmq.exchange.name)
    EXCHANGE_NAME: str = os.getenv('RABBITMQ_EXCHANGE_NAME', 'studio.exchange')

    # ==========================================================================
    # 📥 3. Work Queue (Inbound: Java -> Python)
    # ==========================================================================
    # [작업 요청 경로]
    # 1. 사용자가 웹에서 영상 생성을 요청하면 -> Java가 메시지를 보냄
    # 2. Python Worker(이 프로그램)는 이 큐를 계속 감시하다가 메시지를 꺼내서 작업을 시작함
    
    # 큐 이름 (Java가 생성하고 Python이 구독함)
    WORK_QUEUE_NAME: str = os.getenv('RABBITMQ_WORK_QUEUE_NAME', 'studio.work.queue')
    
    # 라우팅 키 (우편번호 역할: 이 키를 가진 메시지만 위 큐로 배달됨)
    WORK_ROUTING_KEY: str = os.getenv('RABBITMQ_WORK_ROUTING_KEY', 'studio.work.create')

    # ==========================================================================
    # 📤 4. Status Queue (Outbound: Python -> Java)
    # ==========================================================================
    # [상태 보고 경로]
    # 1. Python이 영상 제작 진행률(20%, 50%...)이나 완료/실패 여부를 알릴 때 사용
    # 2. Python이 메시지를 보내면 -> Java가 수신해서 DB를 업데이트하고 프론트엔드에 알림
    
    # 상태 보고용 큐 이름
    STATUS_QUEUE_NAME: str = os.getenv('RABBITMQ_STATUS_QUEUE_NAME', 'studio.status.queue')
    
    # 상태 보고용 라우팅 키
    STATUS_ROUTING_KEY: str = os.getenv('RABBITMQ_STATUS_ROUTING_KEY', 'studio.status.update')

    # ==========================================================================
    # ☁️ 5. Storage & Paths (파일 저장소 및 경로)
    # ==========================================================================
    # [Supabase / Firebase 설정]
    # 영상 업로드를 위한 클라우드 스토리지 설정입니다.
    # 현재는 Firebase를 사용 중이라면 아래 Supabase 설정은 나중을 위해 남겨두거나 무시됩니다.
    SUPABASE_URL: str = os.getenv('SUPABASE_URL', '')
    SUPABASE_KEY: str = os.getenv('SUPABASE_SERVICE_ROLE_KEY', '')
    SUPABASE_BUCKET_NAME: str = os.getenv('SUPABASE_BUCKET_NAME', 'bukae-files')
    
    # [로컬 작업 경로]
    # Docker 컨테이너 내부에서 영상을 만들 때 사용할 임시 폴더입니다.
    TEMP_DIR: str = "/workspace/temp"
    
    # [폰트 경로]
    # 자막 생성 시 사용할 기본 한글 폰트 경로입니다. (없으면 VideoEngine에서 대체 폰트 찾음)
    DEFAULT_FONT_PATH: str = "/workspace/fonts/NanumGothicBold.ttf"

# 전역에서 사용할 설정 인스턴스 생성
config = Config()