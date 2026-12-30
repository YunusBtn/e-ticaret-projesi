package com.yunus.job;

import com.yunus.outbox.KafkaOutboxRelay;
import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * NE İŞE YARAR? KafkaOutboxRelay'i düzenli aralıklarla çalıştırır.
 * <p>
 * HANGİ SORUN? Uygulamanın iki kopyası aynı anda gönderirse olayların sırası karışırdı; kilit tek kopyaya izin verir.
 * <p>
 * BAĞLANTILARI: OutboxRelayJob'ın Kafka'daki eşi. Fark: OutboxRelayJob kilitsizdir, çünkü bildirimde
 * kopyaların işi bölüşmesi sıradan daha değerliydi.
 */
@Component
@RequiredArgsConstructor
public class KafkaRelayJob {

    private final KafkaOutboxRelay kafkaOutboxRelay;

    @Scheduled(fixedDelayString = "${app.outbox.kafka-relay-interval}")
    @SchedulerLock(name = "kafka-relay")
    public void publishPending() {
        int gonderilen;
        do {
            gonderilen = kafkaOutboxRelay.publishBatch();
        } while (gonderilen == KafkaOutboxRelay.BATCH_SIZE);   // tur tam doluysa devamı var demektir
    }
}