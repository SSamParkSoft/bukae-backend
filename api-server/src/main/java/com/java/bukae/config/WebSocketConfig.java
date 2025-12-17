package com.java.bukae.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.NonNull;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.util.Objects;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    @Value("${spring.rabbitmq.host}")
    private String rabbitHost;

    @Value("${spring.rabbitmq.username}")
    private String rabbitUser;

    @Value("${spring.rabbitmq.password}")
    private String rabbitPass;

    @Value("${spring.rabbitmq.stomp-port}")
    private int stompPort;

    @Override
    public void registerStompEndpoints(@NonNull StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .setAllowedOrigins(
                        "https://bukae.co.kr",
                        "https://www.bukae.co.kr",
                        "http://localhost:3000"
                )
                .withSockJS();
    }

    @Override
    public void configureMessageBroker(@NonNull MessageBrokerRegistry registry) {

        // [Message Broker] RabbitMQ STOMP Relay 활성화
        // 내장 브로커 대신 RabbitMQ가 메시지 라우팅을 전담합니다.
        registry.enableStompBrokerRelay("/topic")
                .setRelayHost(Objects.requireNonNull(rabbitHost, "RabbitMQ 호스트 주소가 설정되지 않았습니다."))
                .setRelayPort(stompPort)
                .setClientLogin(Objects.requireNonNull(rabbitUser, "RabbitMQ 사용자 ID가 설정되지 않았습니다."))
                .setClientPasscode(Objects.requireNonNull(rabbitPass, "RabbitMQ 비밀번호가 설정되지 않았습니다."))
                .setSystemLogin(Objects.requireNonNull(rabbitUser, "시스템 로그인 ID가 설정되지 않았습니다."))
                .setSystemPasscode(Objects.requireNonNull(rabbitPass, "시스템 로그인 비밀번호가 설정되지 않았습니다."));

        // [Application Prefix] 클라이언트 -> 서버로 메시지 보낼 때의 접두사
        // 예: /app/chat -> @MessageMapping("/chat")
        registry.setApplicationDestinationPrefixes("/app");
    }
}