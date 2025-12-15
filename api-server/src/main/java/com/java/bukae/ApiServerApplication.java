package com.java.bukae;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@EnableAsync      // 비동기 처리 활성화
@EnableScheduling // 스케줄링 기능 활성화
@SpringBootApplication
public class ApiServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiServerApplication.class, args);
    }

    @PostConstruct
    public void init() {
        // 서버 시간대를 'Asia/Seoul' 로 설정 (Docker/AWS 배포 시 시차 문제 방지)
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
        System.out.println("✅ Server TimeZone set to Asia/Seoul");
    }
}