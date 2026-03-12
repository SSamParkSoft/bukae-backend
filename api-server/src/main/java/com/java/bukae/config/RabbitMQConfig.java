package com.java.bukae.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.InitializingBean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * [RabbitMQ 인프라 설정]
 * <p>
 * RabbitMQ 연결, 메시지 변환기, 큐/Exchange 정의를 담당합니다.
 * t3.micro(RabbitMQ) 및 t3.small(App) 환경을 고려하여 Prefetch 값을 보수적으로 설정합니다.
 * </p>
 */
@Configuration
public class RabbitMQConfig {
    private static final Logger log = LoggerFactory.getLogger(RabbitMQConfig.class);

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

    @Value("${rabbitmq.agent.source.queue.name}")
    private String agentSourceQueueName;
    @Value("${rabbitmq.agent.source.routing.key}")
    private String agentSourceRoutingKey;

    @Value("${rabbitmq.agent.analysis.queue.name}")
    private String agentAnalysisQueueName;
    @Value("${rabbitmq.agent.analysis.routing.key}")
    private String agentAnalysisRoutingKey;

    @Value("${rabbitmq.agent.status.queue.name}")
    private String agentStatusQueueName;
    @Value("${rabbitmq.agent.status.routing.key}")
    private String agentStatusRoutingKey;

    @Value("${rabbitmq.agent.interview.queue.name}")
    private String agentInterviewQueueName;
    @Value("${rabbitmq.agent.interview.routing.key}")
    private String agentInterviewRoutingKey;

    @Value("${rabbitmq.agent.control.queue.name}")
    private String agentControlQueueName;
    @Value("${rabbitmq.agent.control.routing.key}")
    private String agentControlRoutingKey;

    public static final String DLX_EXCHANGE = "studio.dlx";

    @Bean
    public ConnectionFactory connectionFactory() {
        CachingConnectionFactory factory = new CachingConnectionFactory(host, port);
        factory.setUsername(Objects.requireNonNull(username));
        factory.setPassword(Objects.requireNonNull(password));
        factory.setVirtualHost(Objects.requireNonNull(vhost));
        factory.setCacheMode(CachingConnectionFactory.CacheMode.CHANNEL);
        factory.setChannelCacheSize(10);
        return factory;
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory cf) {
        RabbitTemplate template = new RabbitTemplate(Objects.requireNonNull(cf));
        template.setMessageConverter(Objects.requireNonNull(jackson2JsonMessageConverter()));
        return template;
    }

    @Bean
    public AmqpAdmin amqpAdmin(ConnectionFactory connectionFactory) {
        RabbitAdmin rabbitAdmin = new RabbitAdmin(connectionFactory);
        rabbitAdmin.setAutoStartup(true);
        return rabbitAdmin;
    }

    @Bean
    public MessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    /**
     * [Listener Container Factory 설정]
     * <p>
     * 
     * @RabbitListener 어노테이션이 붙은 메서드를 실행하는 컨테이너의 설정을 정의합니다.
     *                 <b>중요:</b> t3.small 환경에서의 OOM 방지를 위해 Prefetch Count를 제한합니다.
     *                 </p>
     */
    @Bean
    public SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(ConnectionFactory connectionFactory) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(jackson2JsonMessageConverter());

        // [Resource Optimization]
        // 한 번에 가져올 메시지 수 (기본값: 250 -> 5로 축소)
        // 처리가 느린 작업이 섞여 있을 때 한 컨슈머가 메시지를 독점하거나 메모리를 과다 점유하는 것을 방지
        factory.setPrefetchCount(5);
        factory.setMissingQueuesFatal(false);

        return factory;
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

    @Bean
    public Queue agentSourceQueue() {
        return createLazyQueue(agentSourceQueueName, agentSourceQueueName + ".dlq");
    }

    @Bean
    public Queue agentSourceDlq() {
        return new Queue(agentSourceQueueName + ".dlq", true);
    }

    @Bean
    public Queue agentAnalysisQueue() {
        return createLazyQueue(agentAnalysisQueueName, agentAnalysisQueueName + ".dlq");
    }

    @Bean
    public Queue agentAnalysisDlq() {
        return new Queue(agentAnalysisQueueName + ".dlq", true);
    }

    @Bean
    public Queue agentStatusQueue() {
        return createLazyQueue(agentStatusQueueName, agentStatusQueueName + ".dlq");
    }

    @Bean
    public Queue agentStatusDlq() {
        return new Queue(agentStatusQueueName + ".dlq", true);
    }

    @Bean
    public Queue agentInterviewQueue() {
        return createLazyQueue(agentInterviewQueueName, agentInterviewQueueName + ".dlq");
    }

    @Bean
    public Queue agentInterviewDlq() {
        return new Queue(agentInterviewQueueName + ".dlq", true);
    }

    @Bean
    public Queue agentControlQueue() {
        return createLazyQueue(agentControlQueueName, agentControlQueueName + ".dlq");
    }

    @Bean
    public Queue agentControlDlq() {
        return new Queue(agentControlQueueName + ".dlq", true);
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

    // [에이전트 파이프라인] App Exchange 바인딩
    @Bean
    public Binding bindAgentSourceQueue() {
        return BindingBuilder.bind(agentSourceQueue()).to(appExchange()).with(agentSourceRoutingKey);
    }

    @Bean
    public Binding bindAgentAnalysisQueue() {
        return BindingBuilder.bind(agentAnalysisQueue()).to(appExchange()).with(agentAnalysisRoutingKey);
    }

    // [에이전트 파이프라인] DLQ 바인딩
    @Bean
    public Binding bindAgentSourceDlq() {
        return BindingBuilder.bind(agentSourceDlq()).to(dlxExchange()).with(agentSourceQueueName + ".dlq");
    }

    @Bean
    public Binding bindAgentAnalysisDlq() {
        return BindingBuilder.bind(agentAnalysisDlq()).to(dlxExchange()).with(agentAnalysisQueueName + ".dlq");
    }

    @Bean
    public Binding bindAgentStatusQueue() {
        return BindingBuilder.bind(agentStatusQueue()).to(appExchange()).with(agentStatusRoutingKey);
    }

    @Bean
    public Binding bindAgentStatusDlq() {
        return BindingBuilder.bind(agentStatusDlq()).to(dlxExchange()).with(agentStatusQueueName + ".dlq");
    }

    @Bean
    public Binding bindAgentInterviewQueue() {
        return BindingBuilder.bind(agentInterviewQueue()).to(appExchange()).with(agentInterviewRoutingKey);
    }

    @Bean
    public Binding bindAgentInterviewDlq() {
        return BindingBuilder.bind(agentInterviewDlq()).to(dlxExchange()).with(agentInterviewQueueName + ".dlq");
    }

    @Bean
    public Binding bindAgentControlQueue() {
        return BindingBuilder.bind(agentControlQueue()).to(appExchange()).with(agentControlRoutingKey);
    }

    @Bean
    public Binding bindAgentControlDlq() {
        return BindingBuilder.bind(agentControlDlq()).to(dlxExchange()).with(agentControlQueueName + ".dlq");
    }

    @Bean
    public InitializingBean agentControlTopologyInitializer(
            AmqpAdmin amqpAdmin,
            @Qualifier("appExchange") TopicExchange appExchange,
            @Qualifier("dlxExchange") TopicExchange dlxExchange,
            @Qualifier("agentControlQueue") Queue agentControlQueue,
            @Qualifier("agentControlDlq") Queue agentControlDlq,
            @Qualifier("bindAgentControlQueue") Binding bindAgentControlQueue,
            @Qualifier("bindAgentControlDlq") Binding bindAgentControlDlq
    ) {
        return () -> {
            log.info("[RabbitMQ] Declaring agent control topology. queue={}, routingKey={}",
                    agentControlQueue.getName(),
                    agentControlRoutingKey);
            amqpAdmin.declareExchange(appExchange);
            amqpAdmin.declareExchange(dlxExchange);
            amqpAdmin.declareQueue(agentControlQueue);
            amqpAdmin.declareQueue(agentControlDlq);
            amqpAdmin.declareBinding(bindAgentControlQueue);
            amqpAdmin.declareBinding(bindAgentControlDlq);
            log.info("[RabbitMQ] Agent control topology declared. queue={}, dlq={}",
                    agentControlQueue.getName(),
                    agentControlDlq.getName());
        };
    }

    // ======================================================
    // Queue Factory (수정됨)
    // ======================================================

    /**
     * @param name          큐 이름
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
