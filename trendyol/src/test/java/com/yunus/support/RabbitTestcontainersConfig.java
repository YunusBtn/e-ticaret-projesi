package com.yunus.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class RabbitTestcontainersConfig {

    // compose.yaml'daki sürümle aynı olmalı
    private static final DockerImageName RABBITMQ_IMAGE =
            DockerImageName.parse("rabbitmq:4.4.2-management-alpine");

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbitmq() {
        return new RabbitMQContainer(RABBITMQ_IMAGE);
    }
}