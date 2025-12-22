# ==============================================================================
# 1단계: 빌드 (Builder Stage)
# ==============================================================================
FROM gradle:8.5.0-jdk17 AS build
WORKDIR /home/gradle/src

# 1-1. 의존성 캐싱 (변경 사항 없을 시 캐시 재사용)
COPY --chown=gradle:gradle build.gradle settings.gradle ./
COPY --chown=gradle:gradle gradle gradle
COPY --chown=gradle:gradle gradlew .

# 1-2. 윈도우 줄바꿈(\r\n) -> 리눅스(\n) 변환 (빌드 오류 방지)
RUN sed -i 's/\r$//' gradlew

# 1-3. 의존성 미리 다운로드
RUN ./gradlew dependencies --no-daemon

# 1-4. 소스 복사 및 빌드 (테스트 제외하고 빌드)
COPY --chown=gradle:gradle src src
RUN ./gradlew build --no-daemon -x test

# ==============================================================================
# 2단계: 실행 (Runner Stage) - 초경량 Alpine 이미지
# ==============================================================================
FROM amazoncorretto:17-alpine
WORKDIR /app

# 2-1. 환경 변수 설정 (타임존 서울 설정 필수)
ENV LANG=C.UTF-8 \
    LC_ALL=C.UTF-8 \
    TZ=Asia/Seoul

# 2-2. 필수 유틸리티만 설치 (Chromium/Fonts 삭제됨)
# dumb-init: 컨테이너의 PID 1 프로세스 관리 (시그널 전달 등 안정성 확보)
RUN apk add --no-cache dumb-init

# 2-3. 보안을 위한 사용자 생성 (root 실행 방지)
RUN addgroup -S appgroup && adduser -S appuser -G appgroup

# 2-4. 빌드 결과물(Jar) 복사
COPY --from=build /home/gradle/src/build/libs/*.jar app.jar

# 2-5. 권한 설정
RUN chown appuser:appgroup app.jar

# 2-6. 사용자 전환
USER appuser

# 2-7. 포트 노출
EXPOSE 8080

# 2-8. 실행 명령
ENTRYPOINT ["/usr/bin/dumb-init", "--", "java", "-XX:MaxRAMPercentage=75", "-XX:+UseContainerSupport", "-jar", "/app/app.jar"]
#test

HEALTHCHECK --interval=30s --timeout=3s \
  CMD wget -qO- http://localhost:8080/actuator/health || exit 1
