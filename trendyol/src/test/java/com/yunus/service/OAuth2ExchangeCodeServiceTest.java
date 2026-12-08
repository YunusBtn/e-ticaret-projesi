package com.yunus.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("OAuth2ExchangeCodeService")
class OAuth2ExchangeCodeServiceTest {

    private final AtomicLong saat = new AtomicLong();

    private final OAuth2ExchangeCodeService service = new OAuth2ExchangeCodeService(saat::get);

    private void ileriSar(Duration sure) {
        saat.addAndGet(sure.toNanos());
    }

    @Test
    @DisplayName("kod TEK kullanımlık: ilk consume kullanıcıyı verir, ikincisi boş döner")
    void kodTekKullanimlik() {
        String kod = service.issue(42L);

        assertThat(service.consume(kod)).contains(42L);
        assertThat(service.consume(kod)).isEmpty();
    }

    @Test
    @DisplayName("kod 60 saniye geçerli: 59. saniyede çalışır, 61. saniyede çalışmaz")
    void kodSuresiDolar() {
        String erkenKod = service.issue(1L);
        String gecKod = service.issue(2L);

        ileriSar(Duration.ofSeconds(59));
        assertThat(service.consume(erkenKod)).contains(1L);

        ileriSar(Duration.ofSeconds(2));
        assertThat(service.consume(gecKod)).isEmpty();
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