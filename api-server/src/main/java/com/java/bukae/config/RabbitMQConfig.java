package com.java.bukae.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.lang.NonNull;


import java.util.HashMap;
import java.util.Map;

/**
 * RabbitMQ 설정 구성 클래스입니다.
 * <p>
 * Exchange, Queue, Binding을 정의하고 JSON 직렬화 방식을 설정합니다.
 * Python Celery 워커와의 상호 운용성을 위해 RabbitMQ 설정을 표준화합니다.
 * </p>
 *
 */
@Configuration
public class RabbitMQConfig {

    // ========================================================================
    // 환경 변수 설정
    // ========================================================================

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

    /** 처리 실패한 메시지를 보관할 Dead Letter Exchange 이름 */
    public static final String DLX_EXCHANGE = "studio.dlx";

    // ========================================================================
    // Bean 정의
    // ========================================================================

    /**
     * JSON 메시지 컨버터를 생성합니다.
     * <p>
     * Java 객체를 JSON 문자열로 직렬화하거나, 수신된 JSON을 Java 객체로 역직렬화합니다.
     * Python Celery와의 통신을 위해 필수적입니다.
     *
     * @return {@link Jackson2JsonMessageConverter} 객체
     */
    @Bean
    public Jackson2JsonMessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    /**
     * RabbitMQ 관리자(Admin) 빈을 생성합니다.
     * <p>
     * 애플리케이션 시작 시, 정의된 Exchange, Queue, Binding이 브로커에 없으면 자동으로 생성합니다.
     *
     * @param connectionFactory RabbitMQ 연결 팩토리
     * @return 구성된 {@link RabbitAdmin} 객체
     */
    @Bean
    public AmqpAdmin amqpAdmin(@NonNull ConnectionFactory connectionFactory) {
        RabbitAdmin admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(true);
        return admin;
    }

    /**
     * RabbitMQ 메시지 전송 및 수신을 위한 템플릿을 생성합니다.
     *
     * @param connectionFactory RabbitMQ 연결 팩토리
     * @return JSON 컨버터가 적용된 {@link RabbitTemplate}
     */
    @Bean
    public RabbitTemplate rabbitTemplate(@NonNull ConnectionFactory connectionFactory,
                                         @NonNull MessageConverter messageConverter) { 
        // 1. ConnectionFactory 주입
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        
        // 2. MessageConverter 주입 (파라미터로 받은 것 사용)
        template.setMessageConverter(messageConverter);
        
        return template;
    }

    /**
     * 메인 Topic Exchange를 정의합니다.
     *
     * @return 내구성(Durable)이 활성화된 {@link TopicExchange}
     */
    @Bean
    public TopicExchange appExchange() {
        return new TopicExchange(exchangeName, true, false);
    }

    /**
     * Dead Letter 처리를 위한 Topic Exchange를 정의합니다.
     *
     * @return DLX용 {@link TopicExchange}
     */
    @Bean
    public TopicExchange dlxExchange() {
        return new TopicExchange(DLX_EXCHANGE, true, false);
    }

    // ========================================================================
    // Work Queue (Spring -> Python)
    // ========================================================================

    /**
     * 작업 요청용 큐(Work Queue)를 정의합니다.
     * <p>
     * <b>설정 특징:</b>
     * <ul>
     * <li>Quorum Queue 사용 (데이터 안전성)</li>
     * <li>Dead Letter Exchange 설정 (처리 실패 시 이동)</li>
     * </ul>
     *
     * @return 구성된 {@link Queue} 객체
     */
    @Bean
    public Queue workQueue() {
        Map<String, Object> args = new HashMap<>();
        args.put("x-dead-letter-exchange", DLX_EXCHANGE);
        args.put("x-dead-letter-routing-key", workQueueName + ".dlq");
        args.put("x-queue-type", "quorum");
        return new Queue(workQueueName, true, false, false, args);
    }

    /**
     * 작업 요청 실패 시 메시지가 이동할 Dead Letter Queue를 정의합니다.
     *
     * @return Work DLQ {@link Queue}
     */
    @Bean
    public Queue workDlq() {
        Map<String, Object> args = new HashMap<>();
        args.put("x-queue-type", "quorum");
        return new Queue(workQueueName + ".dlq", true, false, false, args);
    }

    @Bean
    public Binding bindWorkQueue(Queue workQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(workQueue).to(appExchange).with(workRoutingKey);
    }

    @Bean
    public Binding bindWorkDlq(Queue workDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(workDlq).to(dlxExchange).with(workQueueName + ".dlq");
    }

    // ========================================================================
    // Status Queue (Python -> Spring)
    // ========================================================================

    /**
     * 상태 업데이트 수신용 큐(Status Queue)를 정의합니다.
     *
     * @return 구성된 {@link Queue} 객체
     */
    @Bean
    public Queue statusQueue() {
        Map<String, Object> args = new HashMap<>();
        args.put("x-dead-letter-exchange", DLX_EXCHANGE);
        args.put("x-dead-letter-routing-key", statusQueueName + ".dlq");
        args.put("x-queue-type", "quorum");
        return new Queue(statusQueueName, true, false, false, args);
    }

    @Bean
    public Queue statusDlq() {
        Map<String, Object> args = new HashMap<>();
        args.put("x-queue-type", "quorum");
        return new Queue(statusQueueName + ".dlq", true, false, false, args);
    }

    @Bean
    public Binding bindStatusQueue(Queue statusQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(statusQueue).to(appExchange).with(statusRoutingKey);
    }

    @Bean
    public Binding bindStatusDlq(Queue statusDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(statusDlq).to(dlxExchange).with(statusQueueName + ".dlq");
    }
}