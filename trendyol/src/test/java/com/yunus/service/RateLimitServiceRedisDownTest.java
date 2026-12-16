package com.yunus.service;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;

// 6.3/6.4'teki kapalı port yöntemi: Spring yok, sadece servis + "çökmüş" Redis
@DisplayName("RateLimitService: Redis yokken fail-open")
class RateLimitServiceRedisDownTest {

    private static LettuceConnectionFactory kapaliRedis;
    private static RateLimitService servis;

    @BeforeAll
    static void hazirla() {
        kapaliRedis = new LettuceConnectionFactory(new RedisStandaloneConfiguration("localhost", 1));
        kapaliRedis.afterPropertiesSet();
        kapaliRedis.start();
        servis = new RateLimitService(new StringRedisTemplate(kapaliRedis), "rate:test:", 3, 60);
    }

    @AfterAll
    static void kapat() {
        kapaliRedis.destroy();
    }

    @Test
    @DisplayName("Redis yoksa istek ENGELLENMEZ (izin verilir) ve exception fırlamaz")
    void redisYokken_izinVerilir() {
        assertThat(servis.tryAcquire("10.0.0.9").allowed()).isTrue();
    }
}