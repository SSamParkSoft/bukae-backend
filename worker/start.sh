#!/bin/bash

# 에러 발생 시 즉시 종료
set -e

echo "🚀 [Start.sh] Celery Worker 환경 준비 중..."

# 1. 안전장치: 작업용 임시 폴더 권한 및 생성 확인
# t3.small의 디스크 및 권한 이슈를 방지하기 위해 런타임에 보장합니다.
mkdir -p /workspace/temp
mkdir -p /workspace/fonts

# 2. 실행 권한 위임 ✨
# 스크립트 마지막에 하드코딩된 celery 명령어를 삭제하고 'exec "$@"'를 추가합니다.
# 이렇게 해야 docker run 뒤에 붙인 'celery -A ...' 명령어가 정상적으로 실행됩니다.
echo "📋 전달된 실행 명령어: $@"

# exec를 사용해야 Celery가 OS 시그널을 직접 받아 Graceful Shutdown이 가능해집니다.
exec "$@"