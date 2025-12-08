package com.java.bukae.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.Map;

@Configuration
public class RabbitMQConfig {

    // --- 1. 환경변수 로드 (.env와 매핑) ---
    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.work.queue.name}")
    private String workQueueName;       // studio.work.queue

    @Value("${rabbitmq.work.routing.key}")
    private String workRoutingKey;      // studio.work.create

    @Value("${rabbitmq.status.queue.name}")
    private String statusQueueName;     // studio.status.queue

    @Value("${rabbitmq.status.routing.key}")
    private String statusRoutingKey;    // studio.status.update

    // --- 상수 정의 (DLQ용) ---
    public static final String DLX_EXCHANGE = "studio.dlx";
    
    // DLQ 이름은 일반 큐 이름 뒤에 .dlq만 붙이는 패턴 사용
    public String getWorkDlqName() { return workQueueName + ".dlq"; }
    public String getStatusDlqName() { return statusQueueName + ".dlq"; }

    // --- 기본 설정 Bean ---
    @Bean
    public Jackson2JsonMessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public AmqpAdmin amqpAdmin(ConnectionFactory connectionFactory) {
        RabbitAdmin admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(true);
        return admin;
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jackson2JsonMessageConverter());
        return template;
    }

    @Bean
    public TopicExchange appExchange() {
        return new TopicExchange(exchangeName, true, false);
    }

    @Bean
    public TopicExchange dlxExchange() {
        return new TopicExchange(DLX_EXCHANGE, true, false);
    }

    // --- 2. [Work Queue] 작업 요청용 (Spring -> Worker) ---

    @Bean
    public Queue workQueue() {
        Map<String, Object> args = new HashMap<>();
        args.put("x-dead-letter-exchange", DLX_EXCHANGE);
        args.put("x-dead-letter-routing-key", getWorkDlqName());
        args.put("x-queue-type", "quorum"); // 안정성 확보
        return new Queue(workQueueName, true, false, false, args);
    }

    @Bean
    public Queue workDlq() {
        Map<String, Object> args = new HashMap<>();
        args.put("x-queue-type", "quorum");
        return new Queue(getWorkDlqName(), true, false, false, args);
    }

    // ★★★ [중요] Work Queue 바인딩 (이게 있어야 메시지가 큐로 들어감) ★★★
    @Bean
    public Binding bindWorkQueue(Queue workQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(workQueue).to(appExchange).with(workRoutingKey);
    }

    @Bean
    public Binding bindWorkDlq(Queue workDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(workDlq).to(dlxExchange).with(getWorkDlqName());
    }

    // --- 3. [Status Queue] 상태 수신용 (Worker -> Spring) ---

    @Bean
    public Queue statusQueue() {
        Map<String, Object> args = new HashMap<>();
        args.put("x-dead-letter-exchange", DLX_EXCHANGE);
        args.put("x-dead-letter-routing-key", getStatusDlqName());
        args.put("x-queue-type", "quorum");
        return new Queue(statusQueueName, true, false, false, args);
    }

    @Bean
    public Queue statusDlq() {
        Map<String, Object> args = new HashMap<>();
        args.put("x-queue-type", "quorum");
        return new Queue(getStatusDlqName(), true, false, false, args);
    }

    @Bean
    public Binding bindStatusQueue(Queue statusQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(statusQueue).to(appExchange).with(statusRoutingKey);
    }

    @Bean
    public Binding bindStatusDlq(Queue statusDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(statusDlq).to(dlxExchange).with(getStatusDlqName());
    }
}