package com.java.bukae.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.Map;
import java.util.HashMap;

@Configuration
public class RabbitMQConfig {

    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.routing.key.auto_create_video_from_data}")
    private String autoCreateRoutingKey;

    public static final String SPRING_IN_QUEUE = "spring_in";
    public static final String DLX_EXCHANGE = "bukae.dlx";
    public static final String SPRING_IN_DLQ = "spring_in.dlq";

    public static final String WORKER_STATUS_IN_QUEUE = "worker_status_in";
    public static final String WORKER_STATUS_IN_DLQ = "worker_status_in.dlq";
    public static final String WORKER_STATUS_UPDATE_ROUTING_KEY = "worker.status.update";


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

    // --- Single Ingress Queue Setup ---

    @Bean
    public Queue springInQueue() {
        // RabbitMQ 4.0 대응: Quorum Queue 사용 ("x-queue-type": "quorum")
        Map<String, Object> args = new HashMap<>();
        args.put("x-dead-letter-exchange", DLX_EXCHANGE);
        args.put("x-dead-letter-routing-key", SPRING_IN_DLQ);
        args.put("x-queue-type", "quorum");

        return new Queue(SPRING_IN_QUEUE, true, false, false, args);
    }

    @Bean
    public Queue springInDlq() {
        // DLQ도 안정성을 위해 Quorum Queue로 설정 권장
        Map<String, Object> args = new HashMap<>();
        args.put("x-queue-type", "quorum");

        return new Queue(SPRING_IN_DLQ, true, false, false, args);
    }

    @Bean
    public Binding bindAutoCreateToSpringIn(Queue springInQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(springInQueue).to(appExchange).with(autoCreateRoutingKey);
    }

    @Bean
    public Binding bindSpringInDlq(Queue springInDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(springInDlq).to(dlxExchange).with(SPRING_IN_DLQ);
    }

    // --- Worker Status Update Queue Setup ---

    @Bean
    public Queue workerStatusInQueue() {
        // RabbitMQ 4.0 대응: Quorum Queue 사용
        Map<String, Object> args = new HashMap<>();
        args.put("x-dead-letter-exchange", DLX_EXCHANGE);
        args.put("x-dead-letter-routing-key", WORKER_STATUS_IN_DLQ);
        args.put("x-queue-type", "quorum");

        return new Queue(WORKER_STATUS_IN_QUEUE, true, false, false, args);
    }

    @Bean
    public Queue workerStatusInDlq() {
        // DLQ도 안정성을 위해 Quorum Queue로 설정 권장
        Map<String, Object> args = new HashMap<>();
        args.put("x-queue-type", "quorum");

        return new Queue(WORKER_STATUS_IN_DLQ, true, false, false, args);
    }

    @Bean
    public Binding bindWorkerStatusToAppExchange(Queue workerStatusInQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(workerStatusInQueue).to(appExchange).with(WORKER_STATUS_UPDATE_ROUTING_KEY);
    }

    @Bean
    public Binding bindWorkerStatusDlq(Queue workerStatusInDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(workerStatusInDlq).to(dlxExchange).with(WORKER_STATUS_IN_DLQ);
    }
}