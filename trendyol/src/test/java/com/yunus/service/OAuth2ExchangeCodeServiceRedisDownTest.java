package com.yunus.service;

import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


@DisplayName("OAuth2ExchangeCodeService: Redis yokken 503 (SERVICE_UNAVAILABLE)")
class OAuth2ExchangeCodeServiceRedisDownTest {

    private static LettuceConnectionFactory kapaliRedis;
    private static OAuth2ExchangeCodeService service;

    @BeforeAll
    static void hazirla() {
        kapaliRedis = new LettuceConnectionFactory(new RedisStandaloneConfiguration("localhost", 1));
        kapaliRedis.afterPropertiesSet();
        kapaliRedis.start();
        service = new OAuth2ExchangeCodeService(new StringRedisTemplate(kapaliRedis));
    }

    @AfterAll
    static void kapat() {
        kapaliRedis.destroy();
    }

    @Test
    @DisplayName("issue: Redis yoksa SERVICE_UNAVAILABLE fırlatır (handler bunu ?error=... ile frontend'e iletir)")
    void issue_redisYoksa503() {
        assertThatThrownBy(() -> service.issue(42L))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("consume: Redis yoksa SERVICE_UNAVAILABLE fırlatır (ham 500 yerine anlamlı 503)")
    void consume_redisYoksa503() {
        assertThatThrownBy(() -> service.consume("bir-kod"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("consume: boş kod Redis'e hiç gitmez → Redis yokken bile hata değil, boş döner")
    void consume_bosKod_redisHicCagrilmaz() {
        assertThat(service.consume("   ")).isEmpty();
    }
}