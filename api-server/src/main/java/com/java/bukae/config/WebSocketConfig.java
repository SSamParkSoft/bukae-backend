package com.java.bukae.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.NonNull;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
/**
 * WebSocket 및 STOMP 메시징 설정 클래스.
 * <p>
 * <b>아키텍처 설명:</b>
 * <ul>
 * <li><b>Protocol:</b> WebSocket 프로토콜 위에 STOMP(Simple Text Oriented Messaging Protocol)라는 서브 프로토콜을 사용합니다.</li>
 * <li><b>Broker:</b> 내장 인메모리 브로커 대신 <b>RabbitMQ (External Broker)</b>를 사용하여
 * 메시지 유실 방지 및 다중 서버 환경(Scale-out)에서의 세션 공유를 지원합니다.</li>
 * </ul>
 * </p>
 */
@Slf4j
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    @Value("${spring.rabbitmq.host}") private String rabbitHost;
    @Value("${spring.rabbitmq.username}") private String rabbitUser;
    @Value("${spring.rabbitmq.password}") private String rabbitPass;
    @Value("${spring.rabbitmq.virtual-host}") private String vhost;

    // [중요] RabbitMQ STOMP Plugin 포트는 기본 61613입니다. (AMQP 5672와 다름에 주의)
    // application.yml에 설정이 없으면 기본값 61613을 사용합니다.
    @Value("${spring.rabbitmq.stomp-port:61613}")
    private int stompPort;

    /**
     * [엔드포인트 등록]
     * 클라이언트(프론트엔드)가 웹소켓 연결을 맺을 최초 접속 주소(Handshake URL)를 정의합니다.
     */
    @Override
    public void registerStompEndpoints(@NonNull StompEndpointRegistry registry) {
        registry.addEndpoint("/ws") // 연결 URL: ws://domain/ws
                .setAllowedOrigins(
                        "https://bukae.co.kr",
                        "https://www.bukae.co.kr",
                        "http://localhost:3000"
                )
                .withSockJS(); // WebSocket을 지원하지 않는 구형 브라우저를 위한 Fallback 옵션
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(@NonNull Message<?> message, @NonNull MessageChannel channel) {
                StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);

                if (accessor != null && accessor.getCommand() != null) {
                    // 프론트엔드에서 오는 모든 STOMP 명령어를 로그로 기록
                    log.info("📥 [Inbound WS] Command: {} | Destination: {} | SessionID: {}",
                            accessor.getCommand(), accessor.getDestination(), accessor.getSessionId());
                }
                return message;
            }
        });
    }

    /**
     * [메시지 브로커 설정]
     * 메시지를 중간에서 라우팅하는 브로커(RabbitMQ) 관련 설정을 정의합니다.
     */
    @Override
    public void configureMessageBroker(@NonNull MessageBrokerRegistry registry) {

        // 1. Application Prefix (Client -> Server)
        // 클라이언트가 서버의 비즈니스 로직(@MessageMapping)을 호출할 때 사용하는 접두사입니다.
        // 예: /app/chat.sendMessage
        registry.setApplicationDestinationPrefixes("/app");

        // 2. RabbitMQ External Broker Relay (Server <-> RabbitMQ <-> Client)
        // "/topic", "/queue", "/exchange" 등으로 시작하는 메시지는 외부 브로커(RabbitMQ)로 위임합니다.
        registry.enableStompBrokerRelay("/topic", "/queue", "/exchange", "/amq/queue")
                .setRelayHost(Objects.requireNonNull(rabbitHost, "RabbitMQ Host 설정이 누락되었습니다."))
                .setRelayPort(stompPort)
                .setClientLogin(Objects.requireNonNull(rabbitUser, "RabbitMQ ID 설정이 누락되었습니다."))
                .setClientPasscode(Objects.requireNonNull(rabbitPass, "RabbitMQ Password 설정이 누락되었습니다."))
                .setSystemLogin(rabbitUser)
                .setSystemPasscode(rabbitPass)

                // [필수] Heartbeat 설정 (Network Keep-Alive)
                // AWS ELB, Nginx 등의 로드밸런서는 일정 시간 패킷이 없으면 연결을 끊습니다(RST).
                // 이를 방지하기 위해 10초(10000ms)마다 핑퐁(Ping-Pong) 신호를 주고받습니다.
                .setSystemHeartbeatSendInterval(10000)
                .setSystemHeartbeatReceiveInterval(10000)

                // Virtual Host 설정 (기본값 "/")
                .setVirtualHost(vhost);
    }
}