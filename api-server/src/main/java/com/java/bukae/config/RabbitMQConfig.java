package com.java.bukae.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.Map;

/**
 * <h2>RabbitMQ 인프라 설정</h2>
 *
 * <p>
 * 영상 인코딩 요청, 작업 상태 업데이트 등
 * <b>비동기·고비용 작업을 API 서버에서 분리</b>하기 위한 메시징 인프라 설정입니다.
 * </p>
 *
 * <h3>설계 원칙 (실무 기준)</h3>
 * <ul>
 *   <li>API 서버는 가볍게 (t3.small 최적화)</li>
 *   <li>메시지 유실 방지 (Durable + DLQ)</li>
 *   <li>메모리 보호 (Lazy Queue)</li>
 * </ul>
 */
@Configuration
public class RabbitMQConfig {

    // ======================================================
    // Connection Properties
    // ======================================================

    @Value("${spring.rabbitmq.host}") private String host;
    @Value("${spring.rabbitmq.port}") private int port;
    @Value("${spring.rabbitmq.username}") private String username;
    @Value("${spring.rabbitmq.password}") private String password;
    @Value("${spring.rabbitmq.virtual-host:/celery}") private String vhost;

    // ======================================================
    // Exchange & Routing
    // ======================================================

    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.work.queue.name}")
    private String workQueueName;

    @Value("${rabbitmq.work.routing.key}")
    private String workRoutingKey;

    @Value("${rabbitmq.status.queue.name}")
    private String statusQueueName;

    @Value("${rabbitmq.status.routing.key}")
    private String statusRoutingKey;

    /**
     * Dead Letter Exchange
     * - 모든 실패 메시지를 수집하는 단일 DLX
     */
    public static final String DLX_EXCHANGE = "studio.dlx";

    // ======================================================
    // Connection / Template
    // ======================================================

    /**
     * RabbitMQ Connection Factory
     *
     * <p>
     * t3.small 환경을 고려하여
     * 과도한 채널 캐싱을 피하고 안정성을 우선
     * </p>
     */
    @Bean
    public ConnectionFactory connectionFactory() {
        CachingConnectionFactory factory =
                new CachingConnectionFactory(host, port);

        factory.setUsername(username);
        factory.setPassword(password);
        factory.setVirtualHost(vhost);

        // 채널 캐시 (과도한 동시성 방지)
        factory.setCacheMode(CachingConnectionFactory.CacheMode.CHANNEL);
        factory.setChannelCacheSize(10);

        factory.setConnectionTimeout(5000);
        return factory;
    }

    /**
     * JSON 기반 메시지 전송 템플릿
     * - Python Worker, 다른 JVM 서비스와의 호환성 확보
     */
    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory cf) {
        RabbitTemplate template = new RabbitTemplate(cf);
        template.setMessageConverter(jackson2JsonMessageConverter());
        return template;
    }

    @Bean
    public MessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    // ======================================================
    // Exchanges
    // ======================================================

    @Bean
    public TopicExchange appExchange() {
        return new TopicExchange(exchangeName, true, false);
    }

    @Bean
    public TopicExchange dlxExchange() {
        return new TopicExchange(DLX_EXCHANGE, true, false);
    }

    // ======================================================
    // Queues (Lazy + DLQ)
    // ======================================================

    @Bean
    public Queue workQueue() {
        return createLazyQueue(workQueueName);
    }

    @Bean
    public Queue workDlq() {
        return new Queue(workQueueName + ".dlq", true);
    }

    @Bean
    public Queue statusQueue() {
        return createLazyQueue(statusQueueName);
    }

    @Bean
    public Queue statusDlq() {
        return new Queue(statusQueueName + ".dlq", true);
    }

    // ======================================================
    // Bindings
    // ======================================================

    @Bean
    public Binding bindWorkQueue() {
        return BindingBuilder.bind(workQueue())
                .to(appExchange())
                .with(workRoutingKey);
    }

    @Bean
    public Binding bindStatusQueue() {
        return BindingBuilder.bind(statusQueue())
                .to(appExchange())
                .with(statusRoutingKey);
    }

    @Bean
    public Binding bindDlq() {
        return BindingBuilder.bind(workDlq())
                .to(dlxExchange())
                .with("#");
    }

    // ======================================================
    // Queue Factory
    // ======================================================

    /**
     * Lazy Queue 생성 유틸
     *
     * <p>
     * 메시지를 메모리보다 디스크에 우선 적재하여
     * 트래픽 급증 시에도 브로커 OOM을 방지
     * </p>
     */
    private Queue createLazyQueue(String name) {
        Map<String, Object> args = new HashMap<>();
        args.put("x-queue-mode", "lazy");
        args.put("x-dead-letter-exchange", DLX_EXCHANGE);
        return new Queue(name, true, false, false, args);
    }
}
