package com.yunus.service;

import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

@Component
@Slf4j
@RequiredArgsConstructor
public class OAuth2ExchangeCodeService {

    private static final Duration CODE_TTL = Duration.ofSeconds(60);
    private static final String KEY_PREFIX = "oauth2:code:";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final StringRedisTemplate redisTemplate;

    public String issue(Long userId) {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        String code = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);

        try {
            redisTemplate.opsForValue().set(KEY_PREFIX + code, String.valueOf(userId), CODE_TTL);
        } catch (DataAccessException e) {
            log.warn("Redis'e ulaşılamadı, Google giriş kodu saklanamadı: {}", e.getMessage());
            throw new BusinessException(ErrorType.SERVICE_UNAVAILABLE);
        }
        return code;
    }

    public Optional<Long> consume(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        try {
            String userId = redisTemplate.opsForValue().getAndDelete(KEY_PREFIX + code);
            return Optional.ofNullable(userId).map(Long::valueOf);
        } catch (DataAccessException e) {
            log.warn("Redis'e ulaşılamadı, Google giriş kodu doğrulanamadı: {}", e.getMessage());
            throw new BusinessException(ErrorType.SERVICE_UNAVAILABLE);
        }
    }
}