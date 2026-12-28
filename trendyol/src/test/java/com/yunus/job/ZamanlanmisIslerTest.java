package com.yunus.job;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.scheduling.annotation.Scheduled;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// job paketindeki BÜTÜN işleri kendisi bulur: yarın yeni bir iş yazıp anotasyonu unutursak bu test düşer.
@DisplayName("Zamanlanmış işler: @Scheduled ve @SchedulerLock unutulmadı")
class ZamanlanmisIslerTest {

    private static List<Class<?>> isler() {
        // Varsayılan filtre: @Component taşıyan sınıflar
        return new ClassPathScanningCandidateComponentProvider(true)
                .findCandidateComponents("com.yunus.job").stream()
                .<Class<?>>map(tanim -> sinif(tanim.getBeanClassName()))
                .toList();
    }

    private static Class<?> sinif(String ad) {
        try {
            return Class.forName(ad);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("her işte @Scheduled ve benzersiz adlı @SchedulerLock var; OutboxRelayJob bilerek kilitsiz")
    void anotasyonlarTamam() {
        Map<String, Class<?>> kilitler = new HashMap<>();
        assertThat(isler()).hasSizeGreaterThanOrEqualTo(7);

        for (Class<?> is : isler()) {
            List<Method> zamanlanmis = Arrays.stream(is.getDeclaredMethods())
                    .filter(metot -> metot.isAnnotationPresent(Scheduled.class)).toList();
            assertThat(zamanlanmis).as(is.getSimpleName() + ": @Scheduled yoksa iş hiç çalışmaz").isNotEmpty();

            for (Method metot : zamanlanmis) {
                SchedulerLock kilit = metot.getAnnotation(SchedulerLock.class);
                if (is == OutboxRelayJob.class) {
                    // Kopyalar işi bölüşsün istiyoruz, bunu SKIP LOCKED sağlıyor. Kilit onu yavaşlatırdı
                    assertThat(kilit).isNull();
                    continue;
                }
                assertThat(kilit).as(is.getSimpleName() + ": @SchedulerLock yok, her kopyada çalışır").isNotNull();
                assertThat(kilitler.put(kilit.name(), is))
                        .as("aynı kilit adı iki işte: biri çalışırken diğeri atlanır: " + kilit.name()).isNull();
            }
        }
    }
}