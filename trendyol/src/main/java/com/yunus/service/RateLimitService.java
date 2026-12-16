package com.yunus.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

@Slf4j
public class RateLimitService {

    private static final RedisScript<Long> INCREMENT_SCRIPT =
            RedisScript.of(new ClassPathResource("redis/rate-limit-increment.lua"), Long.class);

    private final StringRedisTemplate redisTemplate;
    private final String keyPrefix;
    private final int maxRequests;
    private final long windowSeconds;

    public RateLimitService(StringRedisTemplate redisTemplate, String keyPrefix, int maxRequests, long windowSeconds) {
        this.redisTemplate = redisTemplate;
        this.keyPrefix = keyPrefix;
        this.maxRequests = maxRequests;
        this.windowSeconds = windowSeconds;
    }

    public record Decision(boolean allowed, long retryAfterSeconds) {

        static Decision allow() {
            return new Decision(true, 0);
        }
    }

    public Decision tryAcquire(String clientId) {
        String key = keyPrefix + clientId;
        try {
            Long count = redisTemplate.execute(INCREMENT_SCRIPT, List.of(key), String.valueOf(windowSeconds));

            if (count == null || count <= maxRequests) {
                return Decision.allow();
            }

            Long ttl = redisTemplate.getExpire(key);
            long retryAfter = (ttl == null || ttl < 1) ? 1 : ttl;
            return new Decision(false, retryAfter);

        } catch (DataAccessException e) {
            log.warn("Redis'e ulaşılamadı, istek sınırlama atlandı (fail-open): {}", e.getMessage());
            return Decision.allow();
        }
    }
}