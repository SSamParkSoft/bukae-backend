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
 * 1. 전용 큐 분리: Search, Detail, Work, Status 독립 운영
 * 2. 신뢰성 보장: 모든 메인 큐에 DLQ(Dead Letter Queue) 및 Lazy Mode 적용
 */
@Configuration
public class RabbitMQConfig {

    @Value("${spring.rabbitmq.host}") private String host;
    @Value("${spring.rabbitmq.port}") private int port;
    @Value("${spring.rabbitmq.username}") private String username;
    @Value("${spring.rabbitmq.password}") private String password;
    @Value("${spring.rabbitmq.virtual-host:/celery}") private String vhost;

    @Value("${rabbitmq.exchange.name}") private String exchangeName;

    // Queue Names & Routing Keys
    @Value("${rabbitmq.work.queue.name}") private String workQueueName;
    @Value("${rabbitmq.work.routing.key}") private String workRoutingKey;
    @Value("${rabbitmq.status.queue.name}") private String statusQueueName;
    @Value("${rabbitmq.status.routing.key}") private String statusRoutingKey;

    @Value("${rabbitmq.product.search.queue.name}") private String productSearchQueueName;
    @Value("${rabbitmq.product.search.routing.key}") private String productSearchRoutingKey;

    @Value("${rabbitmq.product.detail.queue.name}") private String productDetailQueueName;
    @Value("${rabbitmq.product.detail.routing.key}") private String productDetailRoutingKey;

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
    // 2. Exchange (Topic & DLX)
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
    // 3. Queue Registration (Main & DLQ Pairs)
    // ------------------------------------------------------------------------

    @Bean public Queue workQueue() { return createLazyQueue(workQueueName, workQueueName + ".dlq"); }
    @Bean public Queue workDlq() { return new Queue(workQueueName + ".dlq", true); }

    @Bean public Queue statusQueue() { return createLazyQueue(statusQueueName, statusQueueName + ".dlq"); }
    @Bean public Queue statusDlq() { return new Queue(statusQueueName + ".dlq", true); }

    @Bean public Queue productSearchQueue() { return createLazyQueue(productSearchQueueName, productSearchQueueName + ".dlq"); }
    @Bean public Queue productSearchDlq() { return new Queue(productSearchQueueName + ".dlq", true); }

    @Bean public Queue productDetailQueue() { return createLazyQueue(productDetailQueueName, productDetailQueueName + ".dlq"); }
    @Bean public Queue productDetailDlq() { return new Queue(productDetailQueueName + ".dlq", true); }

    // ------------------------------------------------------------------------
    // 4. Bindings
    // ------------------------------------------------------------------------

    @Bean public Binding bindWorkQueue() { return BindingBuilder.bind(workQueue()).to(appExchange()).with(workRoutingKey); }
    @Bean public Binding bindWorkDlq() { return BindingBuilder.bind(workDlq()).to(dlxExchange()).with(workQueueName + ".dlq"); }

    @Bean public Binding bindStatusQueue() { return BindingBuilder.bind(statusQueue()).to(appExchange()).with(statusRoutingKey); }
    @Bean public Binding bindStatusDlq() { return BindingBuilder.bind(statusDlq()).to(dlxExchange()).with(statusQueueName + ".dlq"); }

    @Bean public Binding bindProductSearchQueue() { return BindingBuilder.bind(productSearchQueue()).to(appExchange()).with(productSearchRoutingKey); }
    @Bean public Binding bindProductSearchDlq() { return BindingBuilder.bind(productSearchDlq()).to(dlxExchange()).with(productSearchQueueName + ".dlq"); }

    @Bean
    public Binding bindProductDetailQueue() {
        return BindingBuilder.bind(productDetailQueue()).to(appExchange()).with(productDetailRoutingKey);
    }

    @Bean
    public Binding bindProductDetailDlq() {
        return BindingBuilder.bind(productDetailDlq()).to(dlxExchange()).with(productDetailQueueName + ".dlq");
    }

    // ------------------------------------------------------------------------
    // 5. Helper Methods
    // ------------------------------------------------------------------------

    private Queue createLazyQueue(String name, String dlxRoutingKey) {
        Map<String, Object> args = new HashMap<>();
        args.put("x-queue-mode", "lazy");
        args.put("x-dead-letter-exchange", DLX_EXCHANGE);
        args.put("x-dead-letter-routing-key", dlxRoutingKey);
        return new Queue(name, true, false, false, args);
    }
}