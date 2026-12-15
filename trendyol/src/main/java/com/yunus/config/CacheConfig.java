package com.yunus.config;

import com.yunus.dto.product.ProductResponse;
import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;


@Configuration(proxyBeanMethods = false)
@EnableCaching
public class CacheConfig {

    public static final String PRODUCTS = "products";

    private static final Duration PRODUCTS_TTL = Duration.ofMinutes(10);

    @Bean
    RedisCacheManagerBuilderCustomizer productCacheCustomizer(JsonMapper jsonMapper,
                                                              RedisConnectionFactory connectionFactory) {

        JacksonJsonRedisSerializer<ProductResponse> json =
                new JacksonJsonRedisSerializer<>(jsonMapper, ProductResponse.class);

        RedisCacheConfiguration products = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(PRODUCTS_TTL)
                .disableCachingNullValues()
                .prefixCacheNameWith("cache:")
                .serializeValuesWith(SerializationPair.fromSerializer(json));


        RedisCacheWriter cacheWriter = RedisCacheWriter.create(connectionFactory,
                configurer -> configurer.immediateWrites());

        return builder -> builder
                .cacheWriter(cacheWriter)
                .withCacheConfiguration(PRODUCTS, products)
                .disableCreateOnMissingCache()
                .transactionAware();
    }
}