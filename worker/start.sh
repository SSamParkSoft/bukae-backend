#!/bin/bash

# 에러 발생 시 즉시 종료
set -e

echo "🚀 [Start.sh] Celery Worker 시작 준비 중..."

# 1. 안전장치: 작업용 임시 폴더 생성
# (Python 코드에서도 만들지만, 권한 문제 방지를 위해 여기서도 확인)
mkdir -p /workspace/temp
mkdir -p /workspace/fonts

# 2. Celery 실행
# [수정 1] -A src.celery -> -A src.celery_app (파일명 변경 반영 필수!)
# [수정 2] -Q spring_in -> ${RABBITMQ_WORK_QUEUE_NAME} (환경변수 사용)
# [추가] --concurrency=4 (병렬 처리 개수 명시)

echo "📋 Target Queue: ${RABBITMQ_WORK_QUEUE_NAME}"

celery -A src.celery_app worker \
  --loglevel=info \
  -Q "${RABBITMQ_WORK_QUEUE_NAME}" \
  --concurrency=4