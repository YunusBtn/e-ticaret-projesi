package com.yunus.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Redis altyapısı (Testcontainers)")
class RedisBaglantiTest extends AbstractIntegrationTest {

    @Autowired
    RedisConnectionFactory connectionFactory;   // Boot'un kurduğu Lettuce bağlantı fabrikası

    @Autowired
    StringRedisTemplate redisTemplate;          // anahtar ve değerleri String olarak yazan şablon (Boot hazır kurar)

    @Test
    @DisplayName("testler gerçekten Redis 8.12'ye bağlanıyor")
    void redis812yeBaglanir() {
        // try-with-resources: bağlantı işimiz bitince havuza/fabrikaya geri verilir
        try (RedisConnection baglanti = connectionFactory.getConnection()) {
            Properties bilgi = baglanti.serverCommands().info("server");   // INFO server komutu
            assertThat(bilgi.getProperty("redis_version")).startsWith("8.12");
        }
    }

    @Test
    @DisplayName("SET ... EX: değer yazılır ve TTL atanır")
    void ttlIleYazar() {
        String anahtar = "test:baglanti:ttl";   // testler aynı Redis'i paylaşır; her test kendi anahtarını kullanır

        redisTemplate.opsForValue().set(anahtar, "merhaba", Duration.ofSeconds(30));   // SET anahtar merhaba EX 30

        assertThat(redisTemplate.opsForValue().get(anahtar)).isEqualTo("merhaba");    // GET
        assertThat(redisTemplate.getExpire(anahtar)).isBetween(1L, 30L);             // TTL (saniye)
    }

    @Test
    @DisplayName("GETDEL: değer bir kez okunur, ikinci okumada yoktur")
    void getdelTekKullanimlik() {
        String anahtar = "test:baglanti:getdel";
        redisTemplate.opsForValue().set(anahtar, "42", Duration.ofSeconds(60));

        assertThat(redisTemplate.opsForValue().getAndDelete(anahtar)).isEqualTo("42");   // GETDEL: oku ve sil
        assertThat(redisTemplate.opsForValue().getAndDelete(anahtar)).isNull();          // ikinci kullanım yok
        assertThat(redisTemplate.hasKey(anahtar)).isFalse();                              // anahtar silinmiş
    }
}