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
 * [RabbitMQ 설정 - 개발단계 최적화]
 * <p>
 * ✔ Classic Queue
 * ✔ Lazy Mode (디스크 기반, 대용량 메시지 안전)
 * ✔ DLQ 적용
 * ✔ Celery(ffmpeg 워커)에 최적화
 */
@Configuration
public class RabbitMQConfig {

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

    public static final String DLX_EXCHANGE = "studio.dlx";

    // ------------------------------------------------------------------------
    // 1. Connection / Template
    // ------------------------------------------------------------------------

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

    // ------------------------------------------------------------------------
    // 2. Exchange
    // ------------------------------------------------------------------------

    @Bean
    public TopicExchange appExchange() {
        return new TopicExchange(exchangeName, true, false);
    }

    @Bean
    public TopicExchange dlxExchange() {
        return new TopicExchange(DLX_EXCHANGE, true, false);
    }

    // ------------------------------------------------------------------------
    // 3. Queue
    // ------------------------------------------------------------------------

    @Bean
    public Queue workQueue() {
        return createClassicLazyQueue(workQueueName, workQueueName + ".dlq");
    }

    @Bean
    public Queue workDlq() {
        return createClassicLazyQueue(workQueueName + ".dlq", null);
    }

    @Bean
    public Queue statusQueue() {
        return createClassicLazyQueue(statusQueueName, statusQueueName + ".dlq");
    }

    @Bean
    public Queue statusDlq() {
        return createClassicLazyQueue(statusQueueName + ".dlq", null);
    }

    // ------------------------------------------------------------------------
    // 4. Binding
    // ------------------------------------------------------------------------

    @Bean
    public Binding bindWorkQueue(Queue workQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(workQueue)
                .to(appExchange)
                .with(workRoutingKey);
    }

    @Bean
    public Binding bindWorkDlq(Queue workDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(workDlq)
                .to(dlxExchange)
                .with(workQueueName + ".dlq");
    }

    @Bean
    public Binding bindStatusQueue(Queue statusQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(statusQueue)
                .to(appExchange)
                .with(statusRoutingKey);
    }

    @Bean
    public Binding bindStatusDlq(Queue statusDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(statusDlq)
                .to(dlxExchange)
                .with(statusQueueName + ".dlq");
    }

    // ------------------------------------------------------------------------
    // 5. Helper
    // ------------------------------------------------------------------------

    private Queue createClassicLazyQueue(String name, String dlxRoutingKey) {
        Map<String, Object> args = new HashMap<>();

        // ✅ Classic Lazy Queue
        args.put("x-queue-mode", "lazy");

        if (dlxRoutingKey != null) {
            args.put("x-dead-letter-exchange", DLX_EXCHANGE);
            args.put("x-dead-letter-routing-key", dlxRoutingKey);
        }

        return new Queue(name, true, false, false, args);
    }
}
