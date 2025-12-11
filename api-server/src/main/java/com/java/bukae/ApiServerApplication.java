package com.java.bukae;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@EnableAsync      // 비동기 처리 허용
@EnableScheduling // 스케줄링(Cron) 허용
@SpringBootApplication
public class ApiServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiServerApplication.class, args);
    }

    // [추가] 서버가 켜질 때 딱 한 번 실행됨
    @PostConstruct
    public void init() {
        // 서버의 기본 시간대를 '아시아/서울'로 강제 설정
        // 이게 없으면 도커나 AWS에서 시간이 9시간 차이 나는 경우가 많음
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
        System.out.println("✅ Server TimeZone set to Asia/Seoul");
    }
}