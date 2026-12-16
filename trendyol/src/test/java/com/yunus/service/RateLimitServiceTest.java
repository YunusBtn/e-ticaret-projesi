package com.yunus.service;

import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Servisi KÜÇÜK bir limitle (3 istek / 60 sn) kendimiz kuruyoruz: @Component olmamasının faydası
@DisplayName("RateLimitService (gerçek Redis, sabit pencere)")
class RateLimitServiceTest extends AbstractIntegrationTest {

    private static final String ONEK = "rate:test:";      // uygulamanın "rate:auth:" anahtarlarına karışmasın
    private static final String IP_A = "10.0.0.1";
    private static final String IP_B = "10.0.0.2";

    @Autowired
    StringRedisTemplate redisTemplate;

    private RateLimitService servis;

    @BeforeEach
    void hazirla() {
        redisTemplate.delete(List.of(ONEK + IP_A, ONEK + IP_B));        // önceki testten kalan sayaç olmasın
        servis = new RateLimitService(redisTemplate, ONEK, 3, 60);      // 60 sn'de en fazla 3 istek
    }

    @Test
    @DisplayName("limit içinde izin verilir; 4. istek reddedilir ve Retry-After 1..60 sn")
    void limitAsilincaReddedilir() {
        assertThat(servis.tryAcquire(IP_A).allowed()).isTrue();    // 1
        assertThat(servis.tryAcquire(IP_A).allowed()).isTrue();    // 2
        assertThat(servis.tryAcquire(IP_A).allowed()).isTrue();    // 3

        RateLimitService.Decision dorduncu = servis.tryAcquire(IP_A);
        assertThat(dorduncu.allowed()).isFalse();
        assertThat(dorduncu.retryAfterSeconds()).isBetween(1L, 60L);
    }

    @Test
    @DisplayName("SABİT pencere: sonraki istekler süreyi UZATMAZ (6.3'teki kayan sürenin tersi)")
    void sabitPencere_sureyiUzatmaz() {
        servis.tryAcquire(IP_A);                                         // pencere başladı (TTL 60)

        // "50 sn geçti" durumunu canlandırıyoruz: TTL'i elle 10 sn'ye düşür
        redisTemplate.expire(ONEK + IP_A, Duration.ofSeconds(10));

        servis.tryAcquire(IP_A);                                         // ikinci istek

        // 6.3'te burada TTL yeniden ~900'e çıkıyordu; sabit pencerede 10'da kalmalı
        assertThat(redisTemplate.getExpire(ONEK + IP_A)).isLessThanOrEqualTo(10L);
    }

    @Test
    @DisplayName("IP'ler birbirinden bağımsız: A engellenince B etkilenmez")
    void ipAdresleriBagimsiz() {
        for (int i = 0; i < 4; i++) {
            servis.tryAcquire(IP_A);                                     // A limiti aştı
        }

        assertThat(servis.tryAcquire(IP_A).allowed()).isFalse();
        assertThat(servis.tryAcquire(IP_B).allowed()).isTrue();
    }

    @Test
    @DisplayName("pencere dolunca sayaç sıfırlanır: engellenen IP tekrar istek atabilir")
    void pencereDolunca_sifirlanir() throws InterruptedException {
        for (int i = 0; i < 4; i++) {
            servis.tryAcquire(IP_A);
        }
        assertThat(servis.tryAcquire(IP_A).allowed()).isFalse();

        // 60 sn beklemeyelim: TTL'i 1 ms'ye düşürüp "pencere doldu" durumunu canlandırıyoruz (6.4'teki yöntem)
        redisTemplate.expire(ONEK + IP_A, Duration.ofMillis(1));
        Thread.sleep(20);

        assertThat(servis.tryAcquire(IP_A).allowed()).isTrue();          // yeni pencere, sayaç 1
    }
}