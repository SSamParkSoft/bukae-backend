package com.java.bukae.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.Map;

/**
 * [RabbitMQ 설정]
 * Spring Boot(Producer) <-> Python Celery(Consumer) 간의 비동기 메시징 설정.
 * <p>
 * <b>최신 트렌드 반영 (RabbitMQ 3.13+ / Celery 5.x+):</b>
 * <ul>
 * <li><b>Quorum Queue 사용:</b> 기존 Classic Mirrored Queue가 Deprecated 됨에 따라,
 * 데이터 안전성과 고가용성을 위해 <b>Quorum Queue</b>를 표준으로 사용합니다.</li>
 * <li><b>주의사항:</b> Python Celery 쪽에서도 해당 큐를 정의할 때 반드시
 * <code>queue_arguments={'x-queue-type': 'quorum'}</code> 설정을 맞춰줘야 합니다.
 * 그렇지 않으면 <code>PRECONDITION_FAILED</code> 에러가 발생합니다.</li>
 * </ul>
 * </p>
 */
@Configuration
public class RabbitMQConfig {

    @Value("${rabbitmq.exchange.name}") private String exchangeName;

    // Work (이미지 생성 등 무거운 작업)
    @Value("${rabbitmq.work.queue.name}") private String workQueueName;
    @Value("${rabbitmq.work.routing.key}") private String workRoutingKey;

    // Status (작업 상태 업데이트)
    @Value("${rabbitmq.status.queue.name}") private String statusQueueName;
    @Value("${rabbitmq.status.routing.key}") private String statusRoutingKey;

    // DLX 상수
    public static final String DLX_EXCHANGE = "studio.dlx";

    // --- 1. 기본 빈 설정 ---

    @Bean
    public ConnectionFactory rabbitConnectionFactory(
            @Value("${spring.rabbitmq.host}") String host,
            @Value("${spring.rabbitmq.port}") int port,
            @Value("${spring.rabbitmq.username}") String username,
            @Value("${spring.rabbitmq.password}") String password,
            @Value("${spring.rabbitmq.virtual-host:/}") String vhost
    ) {
        CachingConnectionFactory factory = new CachingConnectionFactory(host, port);

        factory.setUsername(username);
        factory.setPassword(password);
        factory.setVirtualHost(vhost);

        factory.setCacheMode(CachingConnectionFactory.CacheMode.CHANNEL);
        factory.setChannelCacheSize(8);

        // ================== [운영 안정성] ==================
        factory.setConnectionTimeout(3000);
        factory.setRequestedHeartBeat(30);

        return factory;
    }

    @Bean
    public MessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                         MessageConverter messageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(messageConverter);
        return template;
    }

    @Bean
    public AmqpAdmin amqpAdmin(ConnectionFactory connectionFactory) {
        RabbitAdmin admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(true);
        return admin;
    }

    // --- 2. Exchange 정의 ---

    @Bean
    public TopicExchange appExchange() {
        return new TopicExchange(exchangeName, true, false);
    }

    @Bean
    public TopicExchange dlxExchange() {
        return new TopicExchange(DLX_EXCHANGE, true, false);
    }

    // --- 3. Queue & Binding 정의 ---

    // Work Queue (Quorum Type)
    @Bean
    public Queue workQueue() {
        return createQuorumQueue(workQueueName, workQueueName + ".dlq");
    }

    // Work DLQ (Quorum Type)
    @Bean
    public Queue workDlq() {
        return createQuorumQueue(workQueueName + ".dlq", null);
    }

    @Bean
    public Binding bindWorkQueue(Queue workQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(workQueue).to(appExchange).with(workRoutingKey);
    }

    @Bean
    public Binding bindWorkDlq(Queue workDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(workDlq).to(dlxExchange).with(workQueueName + ".dlq");
    }

    // Status Queue (Quorum Type)
    @Bean
    public Queue statusQueue() {
        return createQuorumQueue(statusQueueName, statusQueueName + ".dlq");
    }

    // Status DLQ (Quorum Type)
    @Bean
    public Queue statusDlq() {
        return createQuorumQueue(statusQueueName + ".dlq", null);
    }

    @Bean
    public Binding bindStatusQueue(Queue statusQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(statusQueue).to(appExchange).with(statusRoutingKey);
    }

    @Bean
    public Binding bindStatusDlq(Queue statusDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(statusDlq).to(dlxExchange).with(statusQueueName + ".dlq");
    }

    /**
     * Quorum Queue 생성 헬퍼 메서드
     * <p>
     * <b>설계 의도:</b>
     * RabbitMQ의 차세대 표준인 Quorum Queue를 생성합니다.
     * 메모리 기반이 아닌 디스크 기반(Raft 알고리즘)으로 동작하여 데이터 유실을 방지합니다.
     * </p>
     *
     * @param name          큐 이름
     * @param dlxRoutingKey DLX 라우팅 키 (null 이면 DLX 설정 안 함)
     */
    private Queue createQuorumQueue(String name, String dlxRoutingKey) {
        Map<String, Object> args = new HashMap<>();

        // [핵심] 큐 타입을 'quorum' 으로 명시
        args.put("x-queue-type", "quorum");

        args.put("x-delivery-limit", 5);

        if (dlxRoutingKey != null) {
            args.put("x-dead-letter-exchange", DLX_EXCHANGE);
            args.put("x-dead-letter-routing-key", dlxRoutingKey);
        }

        // Quorum Queue는 반드시 durable=true 여야 함
        return new Queue(name, true, false, false, args);
    }
}