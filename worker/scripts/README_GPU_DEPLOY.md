# 🚀 Bukae GPU Worker 수동 배포 가이드

> 공유 GPU 서버에서 `bukae-ai` 와 같이 돌릴 때는 `GPU_ALLOWED_IDS` 를 반드시 지정하세요.

이 문서는 **CI/CD 없이** GPU 서버(Ubuntu/Conda)에 워커를 수동으로 배포하고 실행하는 절차를 설명합니다.

---

## ✅ 선수 조건 (Prerequisites)

- [ ] **NVIDIA Driver**: `nvidia-smi` 입력 시 GPU 8개가 정상적으로 보여야 함.
- [ ] **Conda**: Anaconda 또는 Miniconda가 설치되어 있어야 함.
- [ ] **Git**: 소스 코드를 내려받기 위한 Git 클라이언트.

---

## 🛠️ 1. 설치 및 업데이트 (Installation)

서버 터미널에서 다음 명령어를 차례대로 수행하세요.

### 1-1. 코드 가져오기
```bash
# 프로젝트 디렉토리로 이동
cd ~/bukae-backend/worker

# 최신 코드 받기
git pull origin main
```

### 1-2. 실행 스크립트 권한 부여
```bash
chmod +x scripts/run_gpu.sh
```

### 1-3. 환경 변수 설정
최초 실행이라면 `.env` 파일을 생성해야 합니다.
```bash
cp .env.example .env

# 파일 편집 (vim 또는 nano 사용)
# AMQP_URL, SUPABASE_KEY 등 필수 값을 채워주세요.
vim .env
```

> **[중요] GPU 설정 확인 (.env / shell)**
> ```ini
> USE_GPU_ACCELERATION="true"
> GPU_ALLOWED_IDS=4,5,6,7
> ```

### 1-4. AWS MQ 를 SSH 터널로 붙여야 하는 경우
GPU 서버에서 AWS MQ `5672` 로 직접 outbound 연결이 안 된다면, AWS 내부에 접근 가능한 bastion/중계 서버를 통해 터널을 열어야 합니다.

`.env` 에 아래 값을 추가하세요.

```ini
# Worker 는 로컬 터널 포트로 접속
RABBITMQ_HOST=127.0.0.1
RABBITMQ_PORT=5672
RABBITMQ_DEFAULT_USER=YOUR_MQ_USERNAME
RABBITMQ_DEFAULT_PASS=YOUR_MQ_PASSWORD
RABBITMQ_VIRTUAL_HOST=/celery

# SSH 터널 설정
MQ_TUNNEL_SSH_HOST=YOUR_BASTION_HOST
MQ_TUNNEL_SSH_USER=ubuntu
MQ_TUNNEL_SSH_PORT=22
MQ_TUNNEL_REMOTE_HOST=YOUR_AWS_MQ_PRIVATE_ENDPOINT
MQ_TUNNEL_REMOTE_PORT=5672
MQ_TUNNEL_LOCAL_PORT=5672
MQ_TUNNEL_BIND_ADDRESS=127.0.0.1

# 필요 시
# MQ_TUNNEL_SSH_IDENTITY_FILE=/home/ubuntu/.ssh/your-key.pem
```

> `AMQP_URL` 을 쓰고 있다면 `amqp://user:pass@127.0.0.1:5672/celery` 처럼 로컬 터널 주소를 보도록 바꾸거나, 아예 제거하고 위 `RABBITMQ_*` 조합을 사용하세요.

---

## ▶️ 2. 서버 실행 (Execution)

`scripts/run_gpu.sh` 스크립트가 Conda 환경 생성부터 실행까지 자동으로 처리합니다.

```bash
# 공유 GPU 서버 기본 예시: render lane = 4,5,6,7
export GPU_ALLOWED_IDS=4,5,6,7
export WORKER_CONCURRENCY=4
nohup ./scripts/run_gpu.sh > worker.log 2>&1 &

# 로그 확인 (실시간)
tail -f worker.log
```

SSH 터널이 필요한 환경이라면 아래 래퍼 스크립트를 사용하세요.

```bash
chmod +x scripts/run_gpu_with_mq_tunnel.sh
nohup ./scripts/run_gpu_with_mq_tunnel.sh > worker.log 2>&1 &
tail -f worker.log
```

**정상 실행 로그 예시:**
```text
🔐 RabbitMQ SSH Tunnel + GPU Worker
✅ SSH 터널 연결 완료 (PID: 12345)
📦 새 가상환경(bukae-worker)을 생성합니다...
🔌 가상환경(bukae-worker) 활성화 중...
🚀 Celery Worker 시작 (GPU Mode - 8x Multi-Process)...
[2024-03-XX XX:XX:XX,XXX: INFO/MainProcess] Connected to amqp://...
[2024-03-XX XX:XX:XX,XXX: INFO/MainProcess] mingle: searching for neighbors
[2024-03-XX XX:XX:XX,XXX: INFO/MainProcess] sync with 8 nodes
```

---

## 🔍 3. 모니터링 및 검증

### 3-1. GPU 부하 확인
작업이 진행 중일 때 아래 명령어로 8개의 GPU가 골고루 사용되는지 확인하세요.
```bash
# 1초마다 갱신 확인
watch -n 1 nvidia-smi
```
*   `ffmpeg` 프로세스가 각 GPU 메모리를 점유하고 있어야 합니다.
*   `Volatile GPU-Util` 수치가 올라가는지 확인하세요.

### 3-2. 프로세스 종료 (재배포 시)
```bash
# 실행 중인 모든 Celery 워커 강제 종료
pkill -f "celery -A src.celery_app"
```

---

## 🐛 문제 해결 (Troubleshooting)

**Q. `conda: command not found` 오류가 뜹니다.**
> Conda가 `~/.bashrc`에 등록되지 않았을 수 있습니다. 아래 명령어로 초기화 후 다시 로그인해 보세요.
> `conda init bash && source ~/.bashrc`

**Q. 인코딩 색감이 이상하거나 깨집니다.**
> `.env`에서 `GPU_PRESET` 값을 `p4` (기본)에서 `p7` (고화질)로 변경해 보세요.

**Q. 메모리 부족(OOM)이 발생합니다.**
> 4K급 고해상도 영상을 8개 동시에 처리하면 VRAM이 부족할 수 있습니다.
> 이 경우 `scripts/run_gpu.sh`에서 `-c 8`을 `-c 4`로 줄여서 실행하세요.
