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
 * <h2>RabbitMQ 인프라 설정 (최종 수정본)</h2>
 */
@Configuration
public class RabbitMQConfig {

    @Value("${spring.rabbitmq.host}") private String host;
    @Value("${spring.rabbitmq.port}") private int port;
    @Value("${spring.rabbitmq.username}") private String username;
    @Value("${spring.rabbitmq.password}") private String password;
    @Value("${spring.rabbitmq.virtual-host:/celery}") private String vhost;

    @Value("${rabbitmq.exchange.name}") private String exchangeName;
    @Value("${rabbitmq.work.queue.name}") private String workQueueName;
    @Value("${rabbitmq.work.routing.key}") private String workRoutingKey;
    @Value("${rabbitmq.status.queue.name}") private String statusQueueName;
    @Value("${rabbitmq.status.routing.key}") private String statusRoutingKey;

    public static final String DLX_EXCHANGE = "studio.dlx";

    @Bean
    public ConnectionFactory connectionFactory() {
        CachingConnectionFactory factory = new CachingConnectionFactory(host, port);
        factory.setUsername(username);
        factory.setPassword(password);
        factory.setVirtualHost(vhost);
        factory.setCacheMode(CachingConnectionFactory.CacheMode.CHANNEL);
        factory.setChannelCacheSize(10);
        return factory;
    }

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
    // Queues (에러 해결 핵심 포인트 ✨)
    // ======================================================

    @Bean
    public Queue workQueue() {
        // DLQ 전전용 라우팅 키를 명시적으로 전달
        return createLazyQueue(workQueueName, workQueueName + ".dlq");
    }

    @Bean
    public Queue workDlq() {
        return new Queue(workQueueName + ".dlq", true);
    }

    @Bean
    public Queue statusQueue() {
        return createLazyQueue(statusQueueName, statusQueueName + ".dlq");
    }

    @Bean
    public Queue statusDlq() {
        return new Queue(statusQueueName + ".dlq", true);
    }

    // ======================================================
    // Bindings (DLQ 바인딩 세분화)
    // ======================================================

    @Bean
    public Binding bindWorkQueue() {
        return BindingBuilder.bind(workQueue()).to(appExchange()).with(workRoutingKey);
    }

    @Bean
    public Binding bindStatusQueue() {
        return BindingBuilder.bind(statusQueue()).to(appExchange()).with(statusRoutingKey);
    }

    /**
     * Work용 DLQ 바인딩
     */
    @Bean
    public Binding bindWorkDlq() {
        return BindingBuilder.bind(workDlq()).to(dlxExchange()).with(workQueueName + ".dlq");
    }

    /**
     * Status용 DLQ 바인딩
     */
    @Bean
    public Binding bindStatusDlq() {
        return BindingBuilder.bind(statusDlq()).to(dlxExchange()).with(statusQueueName + ".dlq");
    }

    // ======================================================
    // Queue Factory (수정됨)
    // ======================================================

    /**
     * @param name 큐 이름
     * @param dlqRoutingKey 실패 시 DLX 로 던질 때 사용할 라우팅 키
     */
    private Queue createLazyQueue(String name, String dlqRoutingKey) {
        Map<String, Object> args = new HashMap<>();
        args.put("x-queue-mode", "lazy");
        args.put("x-dead-letter-exchange", DLX_EXCHANGE);

        // ✨ 에러 해결의 핵심: 로그에 찍힌 그 값을 명시적으로 추가
        args.put("x-dead-letter-routing-key", dlqRoutingKey);

        return new Queue(name, true, false, false, args);
    }
}