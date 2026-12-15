package com.yunus.service;

import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

// Faz 6.4: sahte saat (Ticker) yerine gerçek Redis; zamanı artık Redis tutuyor
@DisplayName("OAuth2ExchangeCodeService (gerçek Redis)")
class OAuth2ExchangeCodeServiceTest extends AbstractIntegrationTest {

    @Autowired
    OAuth2ExchangeCodeService service;

    @Autowired
    StringRedisTemplate redisTemplate;   // TTL'e bakmak ve "süre doldu" durumunu canlandırmak için

    private static String anahtar(String kod) {
        return "oauth2:code:" + kod;     // serviste kullanılan anahtar biçimiyle aynı
    }

    // Kodlar her testte rastgele üretildiği için testler birbirinin anahtarına dokunmuyor;
    // 6.3'teki gibi @BeforeEach temizliğine gerek yok (kalan kodlar 60 sn'de kendiliğinden silinir)

    @Test
    @DisplayName("kod TEK kullanımlık: ilk consume kullanıcıyı verir, ikincisi boş döner")
    void kodTekKullanimlik() {
        String kod = service.issue(42L);

        assertThat(service.consume(kod)).contains(42L);
        assertThat(service.consume(kod)).isEmpty();
    }

    @Test
    @DisplayName("kod 60 sn ömürle yazılır (TTL ≈ 60)")
    void kodAltmisSaniyeOmurlu() {
        String kod = service.issue(1L);

        assertThat(redisTemplate.getExpire(anahtar(kod))).isBetween(55L, 60L);   // TTL komutu (saniye)
    }

    @Test
    @DisplayName("süresi dolan kod çalışmaz")
    void suresiDolanKodCalismaz() throws InterruptedException {
        String kod = service.issue(2L);

        // 60 sn beklemeyelim: TTL'i 1 milisaniyeye düşürüp "süre doldu" durumunu canlandırıyoruz
        redisTemplate.expire(anahtar(kod), Duration.ofMillis(1));
        Thread.sleep(20);   // Redis'in o 1 ms'yi geçmesi için kısa bekleme

        assertThat(service.consume(kod)).isEmpty();
    }

    @Test
    @DisplayName("A kopyasında üretilen kod B kopyasında tüketilir (ve sonra hiçbir kopyada tekrar kullanılamaz)")
    void kopyalarArasiKodPaylasimi() {
        // Aynı Redis'e bağlı iki servis nesnesi = iki uygulama kopyası
        OAuth2ExchangeCodeService kopyaA = new OAuth2ExchangeCodeService(redisTemplate);
        OAuth2ExchangeCodeService kopyaB = new OAuth2ExchangeCodeService(redisTemplate);

        String kod = kopyaA.issue(7L);     // Google dönüşü A'ya düştü

        assertThat(kopyaB.consume(kod)).contains(7L);   // exchange isteği B'ye düştü → çalışıyor
        assertThat(kopyaA.consume(kod)).isEmpty();      // aynı kod artık A'da da yok (tek kullanımlık)
    }

    @ParameterizedTest(name = "kod = \"{0}\" → boş")
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "hic-uretilmemis-kod"})
    @DisplayName("boş veya bilinmeyen kod → boş döner, istisna fırlamaz")
    void gecersizKod_bos(String kod) {
        assertThat(service.consume(kod)).isEmpty();
    }

    @Test
    @DisplayName("üretilen kodlar benzersiz, URL'de güvenle taşınabilir ve 256 bit rastgelelik taşır")
    void kodBicimi() {
        String birinci = service.issue(1L);
        String ikinci = service.issue(1L);

        assertThat(birinci).isNotEqualTo(ikinci);
        assertThat(birinci).matches("[A-Za-z0-9_-]{43}");
    }
}