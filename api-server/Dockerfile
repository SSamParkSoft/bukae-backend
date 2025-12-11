# ==============================================================================
# 1단계: 빌드 (Builder Stage)
# ==============================================================================
FROM gradle:8.5.0-jdk17 AS build
WORKDIR /home/gradle/src

# 1-1. 의존성 캐싱
COPY --chown=gradle:gradle build.gradle settings.gradle ./
COPY --chown=gradle:gradle gradle gradle

# 1-2. 윈도우 줄바꿈 방지
COPY --chown=gradle:gradle gradlew .
RUN sed -i 's/\r$//' gradlew

# 1-3. 의존성 다운로드
RUN ./gradlew dependencies --no-daemon

# 1-4. 소스 복사 및 빌드
COPY --chown=gradle:gradle src src
RUN ./gradlew build --no-daemon -x test

# ==============================================================================
# 2단계: 실행 (Runner Stage) - [변경] Amazon Corretto (Alpine) 사용
# ==============================================================================
# Amazon Corretto는 Alpine 기반이어도 Mac M1/M2(ARM64)를 완벽 지원합니다.
FROM amazoncorretto:17-alpine
WORKDIR /app

# 2-1. 환경 변수 설정
ENV LANG=C.UTF-8 \
    LC_ALL=C.UTF-8 \
    TZ=Asia/Seoul

# 2-2. Chromium & 한글 폰트 설치 (Alpine apk 사용)
# dumb-init, chromium, driver, font 설치
RUN apk add --no-cache \
    chromium \
    chromium-chromedriver \
    font-noto-cjk \
    dumb-init

# 2-3. 사용자 생성 (Alpine 방식)
RUN addgroup -S appgroup && adduser -S appuser -G appgroup

# 2-4. 빌드 결과물 복사
COPY --from=build /home/gradle/src/build/libs/*.jar app.jar

# 2-5. 권한 설정
RUN chown appuser:appgroup app.jar

# 2-6. 사용자 전환
USER appuser

# 2-7. 포트 노출
EXPOSE 8080

# 2-8. 실행 명령 (dumb-init 사용)
ENTRYPOINT ["/usr/bin/dumb-init", "--", "java", "-jar", "/app/app.jar"]