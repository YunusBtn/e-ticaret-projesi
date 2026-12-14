package com.yunus.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

@Component
@Slf4j
@RequiredArgsConstructor
public class LoginAttemptService {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final String KEY_PREFIX = "login:fail:";

    private static final RedisScript<Long> INCREMENT_SCRIPT =
            RedisScript.of(new ClassPathResource("redis/login-fail-increment.lua"), Long.class);

    private final StringRedisTemplate redisTemplate;

    public boolean isBlocked(String username) {
        try {
            String value = redisTemplate.opsForValue().get(key(username));
            return value != null && Long.parseLong(value) >= MAX_FAILED_ATTEMPTS;
        } catch (DataAccessException e) {
            log.warn("Redis'e ulaşılamadı, giriş kilidi kontrolü atlandı (fail-open): {}", e.getMessage());
            return false;
        }
    }

    public void recordFailure(String username) {
        try {
            Long count = redisTemplate.execute(
                    INCREMENT_SCRIPT,
                    List.of(key(username)),
                    String.valueOf(WINDOW.toSeconds()));

            if (count != null && count == MAX_FAILED_ATTEMPTS) {
                log.warn("Giriş deneme sınırı aşıldı, kullanıcı adı geçici olarak kilitlendi: {}", logSafe(username));
            }
        } catch (DataAccessException e) {
            log.warn("Redis'e ulaşılamadı, başarısız giriş sayılamadı (fail-open): {}", e.getMessage());
        }
    }

    public void recordSuccess(String username) {
        try {
            redisTemplate.delete(key(username));
        } catch (DataAccessException e) {
            log.warn("Redis'e ulaşılamadı, giriş sayacı silinemedi: {}", e.getMessage());
        }
    }

    private static String key(String username) {
        return KEY_PREFIX + username;
    }

    private static String logSafe(String value) {
        return value == null ? null : value.replaceAll("[\\r\\n]", "_");
    }
}