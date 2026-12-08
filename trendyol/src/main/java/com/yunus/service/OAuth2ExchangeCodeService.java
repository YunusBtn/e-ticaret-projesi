package com.yunus.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

@Component
public class OAuth2ExchangeCodeService {

    private static final Duration CODE_TTL = Duration.ofSeconds(60);

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final Cache<String, Long> codes;

    public OAuth2ExchangeCodeService() {
        this(Ticker.systemTicker());
    }


    OAuth2ExchangeCodeService(Ticker ticker) {
        this.codes = Caffeine.newBuilder()
                .expireAfterWrite(CODE_TTL)
                .maximumSize(10_000)
                .ticker(ticker)
                .build();
    }

    public String issue(Long userId) {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        String code = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
        codes.put(code, userId);
        return code;
    }

    public Optional<Long> consume(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(codes.asMap().remove(code));
    }
}