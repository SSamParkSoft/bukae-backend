package com.java.bookae.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.Map;

@Configuration
public class RabbitMQConfig {

    public static final String EXCHANGE = "bookae.exchange";
    public static final String DLX_EXCHANGE = "bookae.dlx";
    public static final String SCRIPT_QUEUE = "script.request";
    public static final String EDIT_QUEUE = "edit.request";
    public static final String SCRIPT_DLQ = "script.request.dlq";
    public static final String EDIT_DLQ = "edit.request.dlq";

    // ConnectionFactory와 RabbitTemplate은 Spring Boot 오토컨피그를 사용하되, 메시지 컨버터만 주입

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
        return new TopicExchange(EXCHANGE, true, false);
    }

    @Bean
    public TopicExchange dlxExchange() {
        return new TopicExchange(DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue scriptQueue() {
        return new Queue(SCRIPT_QUEUE, true, false, false, Map.of(
                "x-dead-letter-exchange", DLX_EXCHANGE,
                "x-dead-letter-routing-key", SCRIPT_DLQ
        ));
    }

    @Bean
    public Queue editQueue() {
        return new Queue(EDIT_QUEUE, true, false, false, Map.of(
                "x-dead-letter-exchange", DLX_EXCHANGE,
                "x-dead-letter-routing-key", EDIT_DLQ
        ));
    }

    @Bean
    public Binding bindScriptQueue(Queue scriptQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(scriptQueue).to(appExchange).with(SCRIPT_QUEUE);
    }

    @Bean
    public Binding bindEditQueue(Queue editQueue, TopicExchange appExchange) {
        return BindingBuilder.bind(editQueue).to(appExchange).with(EDIT_QUEUE);
    }

    @Bean
    public Queue scriptDlq() {
        return new Queue(SCRIPT_DLQ, true);
    }

    @Bean
    public Queue editDlq() {
        return new Queue(EDIT_DLQ, true);
    }

    @Bean
    public Binding bindScriptDlq(Queue scriptDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(scriptDlq).to(dlxExchange).with(SCRIPT_DLQ);
    }

    @Bean
    public Binding bindEditDlq(Queue editDlq, TopicExchange dlxExchange) {
        return BindingBuilder.bind(editDlq).to(dlxExchange).with(EDIT_DLQ);
    }
}

