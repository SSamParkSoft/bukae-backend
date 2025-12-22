# ---------------------------------------------------------
# 1. 빌드 단계 (Build Stage)
# ---------------------------------------------------------
  FROM gradle:8.5-jdk17 AS build
  WORKDIR /home/gradle/project
  
  # Gradle 설정 파일만 복사하여 의존성 레이어 캐싱
  COPY build.gradle settings.gradle ./
  RUN gradle dependencies --no-daemon
  
  # 소스 코드 복사 및 애플리케이션 빌드
  COPY src ./src
  # plain jar 생성을 방지하고 실행 가능한 jar(bootJar)만 빌드
  RUN gradle clean bootJar --no-daemon -x test
  
  # ---------------------------------------------------------
  # 2. 실행 단계 (Run Stage)
  # ---------------------------------------------------------
  FROM amazoncorretto:17-alpine
  WORKDIR /app
  
  # 컨테이너 타임존 및 인코딩 설정
  ENV TZ=Asia/Seoul \
      LANG=C.UTF-8 \
      LC_ALL=C.UTF-8
  
  # 1번 프로세스 관리(dumb-init) 및 시간대 데이터(tzdata) 설치
  # 레이어 최소화를 위해 유저 생성까지 하나의 RUN 명령으로 처리
  RUN apk add --no-cache dumb-init tzdata && \
      addgroup -S spring && adduser -S spring -G spring
  
  # 빌드 단계에서 생성된 bootJar 파일만 추출하여 복사
  COPY --from=build /home/gradle/project/build/libs/*.jar app.jar
  
  # 소유권 변경 후 비권한 유저로 전환 (보안)
  RUN chown spring:spring app.jar
  USER spring
  
  # 서비스 포트 노출
  EXPOSE 8080
  
  # 컨테이너 환경에 최적화된 Java 실행 옵션
  # - MaxRAMPercentage: 컨테이너 할당 메모리 대비 힙 영역 비율 설정
  # - UseContainerSupport: 컨테이너의 CPU/MEM 제한을 JVM이 인식하도록 설정
  ENTRYPOINT ["/usr/bin/dumb-init", "--", \
              "java", \
              "-XX:MaxRAMPercentage=75.0", \
              "-XX:+UseContainerSupport", \
              "-Djava.security.egd=file:/dev/./urandom", \
              "-jar", "app.jar"]
  
  # 애플리케이션 헬스체크 (Actuator 사용)
  HEALTHCHECK --interval=30s --timeout=3s --start-period=20s --retries=3 \
    CMD wget -qO- http://localhost:8080/actuator/health | grep UP || exit 1