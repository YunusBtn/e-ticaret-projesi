package com.yunus.service;

import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Faz 6.3: artık gerçek Redis'le çalışıyor (Testcontainers, AbstractIntegrationTest üzerinden)
@DisplayName("LoginAttemptService (gerçek Redis)")
class LoginAttemptServiceTest extends AbstractIntegrationTest {

    private static final String ALI = "ali";
    private static final String VELI = "veli";

    @Autowired
    LoginAttemptService servis;              // Spring'in kurduğu gerçek bean (Redis'e bağlı)

    @Autowired
    StringRedisTemplate redisTemplate;       // Redis'e doğrudan bakmak için (TTL, anahtar silme)

    // Testler aynı Redis'i paylaşıyor: her testten önce kullandığımız sayaçları siliyoruz,
    // yoksa bir testin bıraktığı sayaç diğerini etkiler
    @BeforeEach
    void temizle() {
        redisTemplate.delete(List.of(anahtar(ALI), anahtar(VELI), anahtar("Ali")));
    }

    private static String anahtar(String kullanici) {
        return "login:fail:" + kullanici;    // serviste kullanılan anahtar biçimiyle aynı
    }

    private void basarisizDene(LoginAttemptService s, String kullanici, int kez) {
        for (int i = 0; i < kez; i++) {
            s.recordFailure(kullanici);
        }
    }

    // ===== Eski 4 senaryo: davranış değişmedi =====

    @ParameterizedTest(name = "{0} başarısız deneme → bloklu mu: {1}")
    @CsvSource({
            "0,  false",
            "1,  false",
            "4,  false",
            "5,  true",
            "6,  true",
            "20, true"
    })
    void esikDegeri_kilitDurumu(int denemeSayisi, boolean beklenenBlok) {
        basarisizDene(servis, ALI, denemeSayisi);

        assertThat(servis.isBlocked(ALI)).isEqualTo(beklenenBlok);
    }

    @Test
    @DisplayName("başarılı giriş sayacı sıfırlar: 4 hata + başarı + 4 hata kilitlemez, sıfırdan 5. hata kilitler")
    void basariSayaciSifirlar() {
        basarisizDene(servis, ALI, 4);
        servis.recordSuccess(ALI);

        basarisizDene(servis, ALI, 4);
        assertThat(servis.isBlocked(ALI)).isFalse();

        servis.recordFailure(ALI);
        assertThat(servis.isBlocked(ALI)).isTrue();
    }

    @Test
    @DisplayName("bloklu hesapta recordSuccess kilidi kaldırır (davranış belgeleme: kilit kontrolü çağıranın işi)")
    void blokluHesaptaBasari_kilidiKaldirir() {
        basarisizDene(servis, ALI, 5);
        assertThat(servis.isBlocked(ALI)).isTrue();

        servis.recordSuccess(ALI);

        assertThat(servis.isBlocked(ALI)).isFalse();
    }

    @Test
    @DisplayName("kullanıcılar birbirinden bağımsız: biri kilitlenince diğeri etkilenmez")
    void kullanicilarBagimsiz() {
        basarisizDene(servis, ALI, 5);
        basarisizDene(servis, VELI, 1);

        assertThat(servis.isBlocked(ALI)).isTrue();
        assertThat(servis.isBlocked(VELI)).isFalse();
    }

    // ===== Yeni senaryolar (Faz 6.3) =====

    @Test
    @DisplayName("ilk hatada sayaca 15 dk (900 sn) TTL atanır")
    void ilkHatadaTtlAtanir() {
        servis.recordFailure(ALI);

        assertThat(redisTemplate.getExpire(anahtar(ALI))).isBetween(890L, 900L);   // TTL komutu (saniye)
    }

    @Test
    @DisplayName("kayan süre: her yeni hata 15 dk'yı baştan başlatır")
    void kayanSure_herHatadaSureBastanBaslar() {
        servis.recordFailure(ALI);

        // 15 dk beklemeyelim: "zaman geçti" durumunu TTL'i elle 10 sn'ye düşürerek canlandırıyoruz
        redisTemplate.expire(anahtar(ALI), Duration.ofSeconds(10));

        servis.recordFailure(ALI);   // Lua betiği EXPIRE'ı yeniden çalıştırmalı

        assertThat(redisTemplate.getExpire(anahtar(ALI))).isGreaterThan(800L);   // 10 değil, yeniden ~900
    }

    @Test
    @DisplayName("iki uygulama kopyası aynı sayacı paylaşır: 3 + 2 hata = kilit")
    void kopyalarAyniSayaciPaylasir() {
        // Aynı Redis'e bağlı iki ayrı servis nesnesi = iki ayrı uygulama kopyası
        LoginAttemptService kopyaA = new LoginAttemptService(redisTemplate);
        LoginAttemptService kopyaB = new LoginAttemptService(redisTemplate);

        basarisizDene(kopyaA, ALI, 3);
        basarisizDene(kopyaB, ALI, 2);

        // Caffeine'de her kopya kendi sayacını tutardı (3 ve 2) → kimse kilitlenmezdi
        assertThat(kopyaA.isBlocked(ALI)).isTrue();
        assertThat(kopyaB.isBlocked(ALI)).isTrue();
    }

    @Test
    @DisplayName("anahtar büyük/küçük harfe duyarlı (giriş de duyarlı): 'Ali' kilitlenince 'ali' etkilenmez")
    void anahtarBuyukKucukHarfeDuyarli() {
        basarisizDene(servis, "Ali", 5);

        assertThat(servis.isBlocked("Ali")).isTrue();
        assertThat(servis.isBlocked("ali")).isFalse();
    }
}