#!/bin/bash

# 에러 발생 시 즉시 종료
set -e

echo "🚀 Starting Celery Worker..."

celery -A src.celery worker --loglevel=info -Q spring_in