package com.clouddisk.metadata.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ 配置
 * 定义队列和交换器，确保在消费之前队列已存在
 */
@Configuration
public class RabbitMqConfig {

    public static final String EXCHANGE_NAME = "cloud-disk.object";
    public static final String QUEUE_OBJECT_CREATED = "object.created";
    public static final String QUEUE_OBJECT_DELETED = "object.deleted";

    @Bean
    public TopicExchange objectExchange() {
        return new TopicExchange(EXCHANGE_NAME);
    }

    @Bean
    public Queue objectCreatedQueue() {
        return new Queue(QUEUE_OBJECT_CREATED, true);
    }

    @Bean
    public Queue objectDeletedQueue() {
        return new Queue(QUEUE_OBJECT_DELETED, true);
    }

    @Bean
    public Binding objectCreatedBinding() {
        return BindingBuilder.bind(objectCreatedQueue())
                .to(objectExchange())
                .with("object.created");
    }

    @Bean
    public Binding objectDeletedBinding() {
        return BindingBuilder.bind(objectDeletedQueue())
                .to(objectExchange())
                .with("object.deleted");
    }

    @Bean
    public Jackson2JsonMessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
