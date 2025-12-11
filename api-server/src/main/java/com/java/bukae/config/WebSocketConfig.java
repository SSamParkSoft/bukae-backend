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
                .setAllowedOriginPatterns("*")
                .withSockJS();
    }

    @Override
    public void configureMessageBroker(@NonNull MessageBrokerRegistry registry) {
        
        // RabbitMQ 외부 브로커 활성화
        registry.enableStompBrokerRelay("/topic")
                .setRelayHost(Objects.requireNonNull(rabbitHost, "RabbitMQ Host cannot be null"))
                .setRelayPort(stompPort)
                .setClientLogin(Objects.requireNonNull(rabbitUser, "RabbitMQ User cannot be null"))
                .setClientPasscode(Objects.requireNonNull(rabbitPass, "RabbitMQ Password cannot be null"))
                .setSystemLogin(Objects.requireNonNull(rabbitUser, "System Login cannot be null"))
                .setSystemPasscode(Objects.requireNonNull(rabbitPass, "System Passcode cannot be null"));

        registry.setApplicationDestinationPrefixes("/app");
    }
}