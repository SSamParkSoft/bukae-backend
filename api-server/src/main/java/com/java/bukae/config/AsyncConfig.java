package com.java.bukae.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Configuration
@EnableAsync
public class AsyncConfig {

    // 외부 API 연동 전용 스레드 풀
    @Bean(name = "apiExecutor")
    public Executor apiExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(10);    // 기본 스레드 10개
        executor.setMaxPoolSize(50);     // 최대 50개까지 확장
        executor.setQueueCapacity(100);  // 대기열 100개
        executor.setThreadNamePrefix("Gemini-Thread-");
        executor.initialize();
        return executor;
    }
}