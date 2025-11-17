#!/bin/sh
# Exit immediately if a command exits with a non-zero status.
set -e

# 1. Firebase 인증 정보 파일 생성
# FIREBASE_CREDENTIALS_JSON 환경 변수의 내용으로 /usr/src/app/firebase-key.json 파일을 생성합니다.
# GOOGLE_APPLICATION_CREDENTIALS 환경 변수가 이 경로를 가리키고 있으므로,
# Google Cloud 라이브러리가 인증 정보를 찾을 수 있게 됩니다.
if [ -n "$FIREBASE_CREDENTIALS_JSON" ]; then
  echo "Creating Firebase credentials file from environment variable..."
  echo "$FIREBASE_CREDENTIALS_JSON" > /usr/src/app/firebase-key.json
else
  echo "Warning: FIREBASE_CREDENTIALS_JSON is not set. Firebase integration may fail."
fi

# 2. Celery 워커 실행

# CELERY_QUEUE 환경 변수에서 이 워커가 구독할 큐 이름을 가져옵니다.

if [ -z "$CELERY_QUEUE" ]; then

  echo "Error: CELERY_QUEUE environment variable is not set."

  exit 1

fi



echo "Starting Celery worker for queue: $CELERY_QUEUE"

celery -A app.celery:celery_app worker -l info -Q "$CELERY_QUEUE" -c "${WORKER_CONCURRENCY:-4}"
