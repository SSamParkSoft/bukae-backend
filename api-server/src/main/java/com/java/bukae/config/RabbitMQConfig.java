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
 * [RabbitMQ 실무 최적화 설정 - 최종본]
 * 1. application.properties의 RABBITMQ_DEFAULT_USER 등 환경변수 완벽 대응
 * 2. DLQ(Dead Letter Queue) 자동 생성을 위한 빈 등록 완료
 * 3. Lazy Mode 적용으로 대용량 메시지 처리 안정성 확보
 */
@Configuration
public class RabbitMQConfig {

    @Value("${spring.rabbitmq.host}")
    private String host;

    @Value("${spring.rabbitmq.port}")
    private int port;

    @Value("${spring.rabbitmq.username}")
    private String username;

    @Value("${spring.rabbitmq.password}")
    private String password;

    @Value("${spring.rabbitmq.virtual-host:/celery}")
    private String vhost;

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

    @Value("${rabbitmq.product.search.queue.name}")
    private String productSearchQueueName;

    @Value("${rabbitmq.product.search.routing.key}")
    private String productSearchRoutingKey;

    public static final String DLX_EXCHANGE = "studio.dlx";

    // ------------------------------------------------------------------------
    // 1. Connection & Infrastructure
    // ------------------------------------------------------------------------

    @Bean
    public ConnectionFactory connectionFactory() {
        CachingConnectionFactory factory = new CachingConnectionFactory(host, port);
        factory.setUsername(username);
        factory.setPassword(password);
        factory.setVirtualHost(vhost);

        // 실무급 튜닝: 채널 캐시 및 연결 유지 설정
        factory.setCacheMode(CachingConnectionFactory.CacheMode.CHANNEL);
        factory.setChannelCacheSize(25);
        factory.setConnectionTimeout(5000);
        factory.setRequestedHeartBeat(30);

        return factory;
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jackson2JsonMessageConverter());
        return template;
    }

    @Bean
    public MessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public AmqpAdmin amqpAdmin(ConnectionFactory connectionFactory) {
        return new RabbitAdmin(connectionFactory);
    }

    // ------------------------------------------------------------------------
    // 2. Exchange (메인 및 Dead Letter Exchange)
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
    // 3. Queue (Main 및 DLQ 명시적 등록)
    // ------------------------------------------------------------------------

    // [Work Queue]
    @Bean
    public Queue workQueue() {
        return createLazyQueue(workQueueName, workQueueName + ".dlq");
    }

    @Bean
    public Queue workDlq() {
        return new Queue(workQueueName + ".dlq", true);
    }

    // [Status Queue]
    @Bean
    public Queue statusQueue() {
        return createLazyQueue(statusQueueName, statusQueueName + ".dlq");
    }

    @Bean
    public Queue statusDlq() {
        return new Queue(statusQueueName + ".dlq", true);
    }

    @Bean
    public Queue productSearchQueue() {
        return createLazyQueue(productSearchQueueName, productSearchQueueName + ".dlq");
    }
    @Bean
    public Queue productSearchDlq() {
        return new Queue(productSearchQueueName + ".dlq", true);
    }

    // ------------------------------------------------------------------------
    // 4. Binding
    // ------------------------------------------------------------------------

    // Work Queue Binding
    @Bean
    public Binding bindWorkQueue() {
        return BindingBuilder.bind(workQueue())
                .to(appExchange())
                .with(workRoutingKey);
    }

    @Bean
    public Binding bindWorkDlq() {
        return BindingBuilder.bind(workDlq())
                .to(dlxExchange())
                .with(workQueueName + ".dlq");
    }

    // Status Queue Binding
    @Bean
    public Binding bindStatusQueue() {
        return BindingBuilder.bind(statusQueue())
                .to(appExchange())
                .with(statusRoutingKey);
    }

    @Bean
    public Binding bindStatusDlq() {
        return BindingBuilder.bind(statusDlq())
                .to(dlxExchange())
                .with(statusQueueName + ".dlq");
    }

    @Bean
    public Binding bindProductSearchQueue() {
        return BindingBuilder.bind(productSearchQueue()).to(appExchange()).with(productSearchRoutingKey);
    }
    @Bean
    public Binding bindProductSearchDlq() {
        return BindingBuilder.bind(productSearchDlq()).to(dlxExchange()).with(productSearchQueueName + ".dlq");
    }

    // ------------------------------------------------------------------------
    // 5. Helper Methods
    // ------------------------------------------------------------------------

    private Queue createLazyQueue(String name, String dlxRoutingKey) {
        Map<String, Object> args = new HashMap<>();
        // ✅ Lazy Mode: 메시지를 메모리가 아닌 디스크에 먼저 저장 (대규모 작업에 유리)
        args.put("x-queue-mode", "lazy");

        // ✅ Dead Letter 설정: 처리 실패 시 해당 DLX 와 Routing Key로 이동
        args.put("x-dead-letter-exchange", DLX_EXCHANGE);
        args.put("x-dead-letter-routing-key", dlxRoutingKey);

        return new Queue(name, true, false, false, args);
    }
}