package com.yunus.config;

import com.yunus.dto.product.ProductResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.transaction.TransactionAwareCacheDecorator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
@EnableCaching
@Slf4j
public class CacheConfig implements CachingConfigurer {

    public static final String PRODUCTS = "products";

    private static final Duration PRODUCTS_TTL = Duration.ofMinutes(10);

    @Bean
    RedisCacheManager redisCacheManager(RedisConnectionFactory connectionFactory, JsonMapper jsonMapper) {

        RedisCacheWriter cacheWriter = RedisCacheWriter.create(connectionFactory,
                configurer -> configurer.immediateWrites());

        JacksonJsonRedisSerializer<ProductResponse> json =
                new JacksonJsonRedisSerializer<>(jsonMapper, ProductResponse.class);

        RedisCacheConfiguration products = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(PRODUCTS_TTL)
                .disableCachingNullValues()
                .prefixCacheNameWith("cache:")
                .serializeValuesWith(SerializationPair.fromSerializer(json));

        return new RedisCacheManager(
                cacheWriter,
                RedisCacheConfiguration.defaultCacheConfig(),
                false,
                Map.of(PRODUCTS, products)) {

            @Override
            protected Cache decorateCache(Cache cache) {
                return new SafeTransactionAwareCache(cache);
            }
        };
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new TolerantCacheErrorHandler();
    }

    static class TolerantCacheErrorHandler implements CacheErrorHandler {

        @Override
        public void handleCacheGetError(RuntimeException e, Cache cache, Object key) {
            log.warn("Önbellekten okunamadı, DB'den okunuyor: cache={}, key={}, hata={}", cache.getName(), key, e.toString());
        }

        @Override
        public void handleCachePutError(RuntimeException e, Cache cache, Object key, Object value) {
            log.warn("Önbelleğe yazılamadı: cache={}, key={}, hata={}", cache.getName(), key, e.toString());
        }

        @Override
        public void handleCacheEvictError(RuntimeException e, Cache cache, Object key) {
            log.error("Önbellekten silinemedi, eski kopya TTL dolana kadar kalabilir: cache={}, key={}, hata={}",
                    cache.getName(), key, e.toString());
        }

        @Override
        public void handleCacheClearError(RuntimeException e, Cache cache) {
            log.error("Önbellek temizlenemedi: cache={}, hata={}", cache.getName(), e.toString());
        }
    }

    static class SafeTransactionAwareCache extends TransactionAwareCacheDecorator {

        SafeTransactionAwareCache(Cache targetCache) {
            super(targetCache);
        }

        @Override
        public void put(Object key, Object value) {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                commitSonrasi("yazılamadı", key, () -> getTargetCache().put(key, value));
            } else {
                getTargetCache().put(key, value);
            }
        }

        @Override
        public void evict(Object key) {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                commitSonrasi("silinemedi", key, () -> getTargetCache().evict(key));
            } else {
                getTargetCache().evict(key);
            }
        }

        @Override
        public void clear() {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                commitSonrasi("temizlenemedi", "*", () -> getTargetCache().clear());
            } else {
                getTargetCache().clear();
            }
        }

        private void commitSonrasi(String islem, Object key, Runnable is) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        is.run();
                    } catch (RuntimeException e) {
                        log.error("Commit sonrası önbellekten {}: cache={}, key={}, hata={}",
                                islem, getName(), key, e.toString());
                    }
                }
            });
        }
    }
}