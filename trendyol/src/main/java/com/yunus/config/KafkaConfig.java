package com.yunus.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration(proxyBeanMethods = false)
public class KafkaConfig {

    public static final String ORDER_EVENTS_TOPIC = "trendyol.order-events";


    @Bean
    NewTopic orderEventsTopic() {
        return TopicBuilder
                .name(ORDER_EVENTS_TOPIC)
                .partitions(3)
                .replicas(1)
                .build();
    }
}
