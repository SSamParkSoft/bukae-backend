# 1단계: Gradle을 사용하여 애플리케이션 빌드
FROM gradle:8.5.0-jdk17 AS build
WORKDIR /home/gradle/src
COPY --chown=gradle:gradle . .
# '--no-daemon' 옵션은 Docker 환경에서 빌드 후 프로세스가 깔끔하게 종료되도록 합니다.
RUN ./gradlew build --no-daemon

# 2단계: 실행을 위한 최종 이미지 생성
FROM eclipse-temurin:17-jre-jammy
WORKDIR /app

# non-root 사용자 생성
RUN useradd -ms /bin/bash appuser

# 빌드 단계에서 생성된 JAR 파일을 복사
COPY --from=build /home/gradle/src/build/libs/*.jar app.jar

# 파일 소유권을 appuser로 변경
RUN chown appuser:appuser app.jar

# non-root 사용자로 전환
USER appuser

# 4. 애플리케이션 포트 노출
EXPOSE 8080

# 5. 애플리케이션 실행
ENTRYPOINT ["java","-jar","/app/app.jar"]
