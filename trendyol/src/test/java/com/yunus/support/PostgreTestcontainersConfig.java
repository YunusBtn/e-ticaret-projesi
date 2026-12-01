package com.yunus.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class PostgreTestcontainersConfig {
    
    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres(){

        return new PostgreSQLContainer(DockerImageName.parse("postgres:18"))
                .withDatabaseName("trendyol")
                .withUrlParam("currentSchema", "trendyol");

    }







}
