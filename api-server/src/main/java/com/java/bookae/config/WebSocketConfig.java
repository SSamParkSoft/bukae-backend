package com.java.bookae.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // 클라이언트가 WebSocket 연결을 생성할 때 사용할 엔드포인트를 등록합니다.
        // SockJS는 WebSocket을 지원하지 않는 브라우저에서도 유사한 경험을 제공합니다.
        registry.addEndpoint("/ws").setAllowedOriginPatterns("*").withSockJS();
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // 내장 심플 브로커 사용 (단일 인스턴스 구성에 적합)
        registry.enableSimpleBroker("/topic");

        // 클라이언트가 서버로 메시지를 보낼 때 사용할 접두사를 설정합니다.
        // 예를 들어, 클라이언트는 /app/hello 로 메시지를 보낼 수 있습니다.
        registry.setApplicationDestinationPrefixes("/app");
    }
}
