package com.java.bukae;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

/**
 * <h2>[Application Entry Point]</h2>
 * <p>
 * Spring Boot 애플리케이션의 구동 시점이며, 전역 환경 설정(Context Configuration)을 담당합니다.
 * </p>
 *
 * <h3>🛠 전역 설정 요약</h3>
 * <ul>
 * <li><b>@EnableScheduling:</b> 정기적인 배치 작업(예: 통계 집계, 데이터 정리) 실행을 위한 스케줄러를
 * 활성화합니다.</li>
 * <li><b>TimeZone Strategy:</b> 클라우드 환경(AWS/Docker)의 기본 시간대(UTC)와 관계없이, 애플리케이션
 * 레벨에서 'Asia/Seoul' 로 시간을 고정합니다.</li>
 * </ul>
 */
@Slf4j // System.out.println 대신 표준 로거(SLF4J) 사용
@EnableScheduling
@ConfigurationPropertiesScan
@SpringBootApplication
public class ApiServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiServerApplication.class, args);
    }

    /**
     * <h3>[Global TimeZone Initialization]</h3>
     * <p>
     * 애플리케이션이 시작된 직후(PostConstruct), JVM의 기본 시간대를 한국 표준시(KST)로 강제 설정합니다.
     * </p>
     * <b>주의:</b> 이 설정은 JVM 레벨에서 동작하므로 `LocalDateTime.now()` 등에 영향을 줍니다.
     * 다만, DB 저장 시에는 JDBC URL의 타임존 설정(`serverTimezone=Asia/Seoul`)과 일치시켜야 혼동을 막을 수
     * 있습니다.
     */
    @PostConstruct
    public void init() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
        log.info("[서버 초기화] 기본 타임존을 Asia/Seoul(KST)로 설정했습니다.");
    }
}
