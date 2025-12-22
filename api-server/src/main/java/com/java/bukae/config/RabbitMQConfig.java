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
 * [RabbitMQ 실무 최적화 설정]
 * - application.properties에 정의된 환경변수 매핑 구조를 그대로 사용
 * - Connection 가용성 및 대규모 처리를 위한 Lazy Queue/DLQ 적용
 */
@Configuration
public class RabbitMQConfig {

    // 1. application.properties에 정의된 키값과 정확히 일치시킴
    @Value("${spring.rabbitmq.host}")
    private String host;

    @Value("${spring.rabbitmq.port}")
    private int port;

    @Value("${spring.rabbitmq.username}")
    private String username;

    @Value("${spring.rabbitmq.password}")
    private String password;

    @Value("${spring.rabbitmq.virtual-host:/}")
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

    public static final String DLX_EXCHANGE = "studio.dlx";

    // ------------------------------------------------------------------------
    // 1. Connection / Template (인증 정보 주입 핵심)
    // ------------------------------------------------------------------------

    @Bean
    public ConnectionFactory connectionFactory() {
        // properties를 통해 주입받은 필드값들을 사용
        CachingConnectionFactory factory = new CachingConnectionFactory(host, port);
        factory.setUsername(username);
        factory.setPassword(password);
        factory.setVirtualHost(vhost);

        // 실무 설정: 채널 캐시 및 타임아웃 최적화
        factory.setCacheMode(CachingConnectionFactory.CacheMode.CHANNEL);
        factory.setChannelCacheSize(25); // 동시 처리량이 많을 경우를 대비
        factory.setConnectionTimeout(5000);
        factory.setRequestedHeartBeat(30); // 연결 유지 확인 주기

        return factory;
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jackson2JsonMessageConverter());
        // 메시지 전송 보장(Confirm/Return)이 필요한 경우 여기서 추가 설정 가능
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
    // 2. Exchange / Queue / Binding (비즈니스 로직)
    // ------------------------------------------------------------------------

    @Bean
    public TopicExchange appExchange() {
        return new TopicExchange(exchangeName, true, false);
    }

    @Bean
    public TopicExchange dlxExchange() {
        return new TopicExchange(DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue workQueue() {
        return createLazyQueue(workQueueName, workQueueName + ".dlq");
    }

    @Bean
    public Queue statusQueue() {
        return createLazyQueue(statusQueueName, statusQueueName + ".dlq");
    }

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

    /**
     * Lazy Queue 생성 헬퍼 메소드
     * - 메시지를 메모리가 아닌 디스크에 우선 저장하여 대규모 트래픽에서 안정성 확보
     */
    private Queue createLazyQueue(String name, String dlxRoutingKey) {
        Map<String, Object> args = new HashMap<>();
        args.put("x-queue-mode", "lazy");
        if (dlxRoutingKey != null) {
            args.put("x-dead-letter-exchange", DLX_EXCHANGE);
            args.put("x-dead-letter-routing-key", dlxRoutingKey);
        }
        return new Queue(name, true, false, false, args);
    }
}