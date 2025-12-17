package com.java.bukae.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.NonNull;

import java.util.HashMap;
import java.util.Map;

/**
 * [RabbitMQ 설정]
 * Python Celery 워커와 통신하기 위한 Exchange, Queue, Binding을 정의합니다.
 */
@Configuration
public class RabbitMQConfig {

    @Value("${rabbitmq.exchange.name}") private String exchangeName;
    @Value("${rabbitmq.work.queue.name}") private String workQueueName;
    @Value("${rabbitmq.work.routing.key}") private String workRoutingKey;
    @Value("${rabbitmq.status.queue.name}") private String statusQueueName;
    @Value("${rabbitmq.status.routing.key}") private String statusRoutingKey;

    public static final String DLX_EXCHANGE = "studio.dlx";

    // --- 기본 빈 설정 ---
    @Bean
    public Jackson2JsonMessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public AmqpAdmin amqpAdmin(@NonNull ConnectionFactory connectionFactory) {
        RabbitAdmin admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(true);
        return admin;
    }

    @Bean
    public RabbitTemplate rabbitTemplate(@NonNull ConnectionFactory connectionFactory,
                                         @NonNull MessageConverter messageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(messageConverter);
        return template;
    }

    // --- Exchange 정의 ---
    @Bean
    public TopicExchange appExchange() {
        return new TopicExchange(exchangeName, true, false);
    }

    @Bean
    public TopicExchange dlxExchange() {
        return new TopicExchange(DLX_EXCHANGE, true, false);
    }

    // --- Queue & Binding 정의 ---

    // 1. Work Queue (메인) - 실패 시 .dlq 로 이동
    @Bean
    public Queue workQueue() {
        return createQueue(workQueueName, workQueueName + ".dlq");
    }

    // 1-1. Work DLQ (재시도용) - DLX 설정 없음
    @Bean
    public Queue workDlq() {
        return createQueue(workQueueName + ".dlq", null);
    }

    @Bean
    public Binding bindWorkQueue(Queue workQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(workQueue).to(appExchange).with(workRoutingKey);
    }

    @Bean
    public Binding bindWorkDlq(Queue workDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(workDlq).to(dlxExchange).with(workQueueName + ".dlq");
    }

    // 2. Status Queue (메인) - 실패 시 .dlq 로 이동
    @Bean
    public Queue statusQueue() {
        return createQueue(statusQueueName, statusQueueName + ".dlq");
    }

    // 2-1. Status DLQ (재시도용) - DLX 설정 없음
    @Bean
    public Queue statusDlq() {
        return createQueue(statusQueueName + ".dlq", null);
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
     * 큐 생성 공통 메서드
     * @param name 큐 이름
     * @param dlxRoutingKey 실패 시 보낼 DLX 라우팅 키 (null 이면 DLX 설정 안 함)
     */
    private Queue createQueue(String name, String dlxRoutingKey) {
        Map<String, Object> args = new HashMap<>();

        // 공통 설정: Quorum Queue (안정성)
        args.put("x-queue-type", "quorum");

        // DLX 설정 (메인 큐인 경우에만 적용)
        if (dlxRoutingKey != null) {
            args.put("x-dead-letter-exchange", DLX_EXCHANGE);
            args.put("x-dead-letter-routing-key", dlxRoutingKey);
        }

        return new Queue(name, true, false, false, args);
    }
}