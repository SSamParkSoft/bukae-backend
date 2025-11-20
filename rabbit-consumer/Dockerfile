# Python 3.11을 기반 이미지로 사용
FROM python:3.11-slim

# 작업 디렉토리 설정
WORKDIR /usr/src/app

# 의존성 설치
COPY requirements.txt ./
RUN pip install --no-cache-dir -r requirements.txt

# 소스 코드 복사
COPY . .

# non-root 사용자 생성 및 소유권 변경
RUN useradd -ms /bin/bash appuser && chown -R appuser:appuser /usr/src/app

# non-root 사용자로 전환
USER appuser

# 컨테이너 실행 시 consumer.py 실행
CMD ["python", "consumer.py"]
