# ==============================================================================
# 1단계: 빌드 (Builder Stage)
# ==============================================================================
FROM gradle:8.5.0-jdk17 AS build
WORKDIR /home/gradle/src

# 1-1. 의존성 캐싱을 위한 파일 복사
# 소스 코드(src)보다 설정 파일들을 먼저 복사해야, 소스만 바꼈을 때 라이브러리를 다시 안 받습니다.
COPY --chown=gradle:gradle build.gradle settings.gradle ./
COPY --chown=gradle:gradle gradle gradle

# 1-2. 윈도우 줄바꿈(\r\n) 문제 방지 (필수!)
# gradlew 실행 시 'bad interpreter' 에러 방지
COPY --chown=gradle:gradle gradlew .
RUN sed -i 's/\r$//' gradlew

# 1-3. 의존성 다운로드 (소스 코드 복사 전에 실행)
# --no-daemon: 도커 환경에서 메모리 절약 및 프로세스 종료 보장
RUN ./gradlew dependencies --no-daemon

# 1-4. 실제 소스 코드 복사 및 빌드
COPY --chown=gradle:gradle src src
RUN ./gradlew build --no-daemon -x test
# (-x test: 빌드 시간 단축을 위해 테스트는 건너뜀. CI/CD 파이프라인이 따로 있다면 제외)

# ==============================================================================
# 2단계: 실행 (Runner Stage)
# ==============================================================================
FROM eclipse-temurin:17-jre-jammy
WORKDIR /app

# 2-1. 환경 변수 설정 (한글 깨짐 방지 & 시간대)
ENV LANG=C.UTF-8 \
    LC_ALL=C.UTF-8 \
    TZ=Asia/Seoul

# 2-2. Non-root 사용자 생성 (보안)
RUN useradd -ms /bin/bash appuser

# 2-3. 빌드 결과물 복사
# libs/*.jar가 여러 개일 경우(plain jar 등)를 대비해 가장 확실한 bootJar 하나만 복사하도록 하는 게 좋음
# 여기서는 편의상 *.jar로 하되, build.gradle에서 'bootJar' 설정이 잘 되어 있다고 가정
COPY --from=build /home/gradle/src/build/libs/*.jar app.jar

# 2-4. 권한 설정
RUN chown appuser:appuser app.jar

# 2-5. 사용자 전환
USER appuser

# 2-6. 포트 노출
EXPOSE 8080

# 2-7. 실행 명령
# java 실행 옵션(JAVA_OPTS)을 환경변수로 받을 수 있게 설정하면 나중에 메모리 튜닝할 때 편함
ENTRYPOINT ["sh", "-c", "java ${JAVA_OPTS} -jar /app/app.jar"]