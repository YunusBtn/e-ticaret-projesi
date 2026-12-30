package com.yunus.integration;

import com.yunus.job.MessageCleanupJob;
import com.yunus.repository.OutboxRepository;
import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Yanlış satırı silen temizlik, hiç temizlik yapmamaktan kötüdür: gönderilmemiş mesaj geri gelmez.
@DisplayName("Mesaj temizliği ve ShedLock")
class MesajTemizligiTest extends AbstractIntegrationTest {

    @Autowired MessageCleanupJob job;
    @Autowired OutboxRepository outboxRepository;
    @Autowired JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void temizle() {
        jdbcTemplate.update("delete from trendyol.outbox_events");
        jdbcTemplate.update("delete from trendyol.processed_messages");
        kilitleriAc();
    }

    // Satırı SİLMİYORUZ: ShedLock satırın var olduğunu bellekte tutar. Silinirse uygulama yeniden başlayana kadar kilit alamaz
    private void kilitleriAc() {
        jdbcTemplate.update("update trendyol.shedlock set lock_until = locked_at");
    }

    private UUID outboxSatiri(LocalDateTime olusturuldu, LocalDateTime gonderildi) {
        return outboxSatiri(olusturuldu, gonderildi, gonderildi);
    }

    private UUID outboxSatiri(LocalDateTime olusturuldu, LocalDateTime rabbitmq, LocalDateTime kafka) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                insert into trendyol.outbox_events
                    (event_id, event_type, payload, created_at, published_at, kafka_published_at)
                values (?, 'order.paid', '{}'::jsonb, ?, ?, ?)
                """, id, olusturuldu, rabbitmq, kafka);
        return id;
    }

    private UUID islenmisMesaj(LocalDateTime islendi) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("insert into trendyol.processed_messages (event_id, consumer, processed_at) values (?, 'test', ?)",
                id, islendi);
        return id;
    }

    @Test
    @DisplayName("süresi dolanlar silinir; yeniler ve eski ama GÖNDERİLMEMİŞ mesaj kalır")
    void sadeceIsiBitenlerSilinir() {
        LocalDateTime simdi = LocalDateTime.now();
        outboxSatiri(simdi.minusDays(9), simdi.minusDays(8));                                  // silinmeli
        UUID yeniGonderilmis = outboxSatiri(simdi.minusDays(20), simdi.minusDays(6));          // eski ama yeni gönderilmiş
        UUID gonderilmemis = outboxSatiri(simdi.minusDays(20), null);                          // RabbitMQ kapalı kalmış
        UUID kafkayaGitmemis = outboxSatiri(simdi.minusDays(20), simdi.minusDays(19), null);   // Kafka kapalı kalmış
        islenmisMesaj(simdi.minusDays(31));                                                    // silinmeli
        UUID yeniIslenmis = islenmisMesaj(simdi.minusDays(29));

        job.deleteOldMessages();

        assertThat(jdbcTemplate.queryForList("select event_id from trendyol.outbox_events", UUID.class))
                .containsExactlyInAnyOrder(yeniGonderilmis, gonderilmemis, kafkayaGitmemis);
        assertThat(jdbcTemplate.queryForList("select event_id from trendyol.processed_messages", UUID.class))
                .containsExactly(yeniIslenmis);
    }

    @Test
    @DisplayName("ShedLock: kilit doluyken gelen ikinci çalıştırma atlanır, kilit açılınca iş yine çalışır")
    void kilitDoluykenAtlanir() {
        LocalDateTime simdi = LocalDateTime.now();
        job.deleteOldMessages();                              // birinci kopya: kilidi aldı, en az 1 dakika dolu
        outboxSatiri(simdi.minusDays(9), simdi.minusDays(8));

        job.deleteOldMessages();                              // ikinci kopya: atlamalı
        assertThat(outboxSayisi()).isEqualTo(1);

        kilitleriAc();                                        // kilidin süresi dolmuş gibi
        job.deleteOldMessages();
        assertThat(outboxSayisi()).isZero();
    }

    @Test
    @DisplayName("bekleyen mesaj sayımı: sadece eski ve gönderilmemiş olanlar")
    void bekleyenMesajSayimi() {
        LocalDateTime simdi = LocalDateTime.now();
        outboxSatiri(simdi.minusMinutes(10), null);           // takılmış: sayılmalı
        outboxSatiri(simdi, null);                            // yeni yazıldı, birazdan gider
        outboxSatiri(simdi.minusMinutes(10), simdi);          // gönderilmiş
        outboxSatiri(simdi.minusMinutes(10), simdi, null);    // sadece Kafka'ya gidememiş

        assertThat(outboxRepository.countUnpublishedBefore(simdi.minusMinutes(5))).isEqualTo(1);
        assertThat(outboxRepository.countUnpublishedToKafkaBefore(simdi.minusMinutes(5))).isEqualTo(2);
    }

    private int outboxSayisi() {
        return jdbcTemplate.queryForObject("select count(*) from trendyol.outbox_events", Integer.class);
    }
}