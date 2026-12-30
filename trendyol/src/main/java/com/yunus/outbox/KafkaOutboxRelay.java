package com.yunus.outbox;

import com.yunus.config.KafkaConfig;
import com.yunus.repository.OutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.concurrent.ExecutionException;

/**
 * NE İŞE YARAR? outbox tablosundaki olayları sırayla Kafka'ya taşır.
 * <p>
 * HANGİ SORUN? Kafka kapalıyken olaylar kaybolmaz, açılınca kaldığı yerden devam eder. RabbitMQ'ya gönderen
 * OutboxRelay'den ayrı olduğu için biri durunca diğeri etkilenmez.
 * <p>
 * BAĞLANTILARI: KafkaRelayJob çağırır -> OutboxRepository'den okur -> Kafka -> OrderHistoryConsumer.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class KafkaOutboxRelay {

    public static final int BATCH_SIZE = 100;

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;   // <key, mesaj>
    private final JsonMapper jsonMapper;

    // @Transactional bilerek yok: Kafka'nın cevabını beklerken veritabanı bağlantısını meşgul etmeyelim.
    // Kafka aldı ama işaretleyemeden çökersek olay ikinci kez gider: okuyan taraf buna hazır olmalı (at-least-once)
    public int publishBatch() {
        int gonderilen = 0;
        for (OutboxMessage mesaj : outboxRepository.findUnpublishedToKafka(BATCH_SIZE)) {
            if (!send(mesaj)) {
                // Gitmeyeni atlayıp devam etseydik "kargolandı", "ödendi"den önce yazılabilirdi. Dur, sonraki turda buradan dene
                break;
            }
            outboxRepository.markPublishedToKafka(mesaj.id());
            gonderilen++;
        }
        return gonderilen;
    }

    private boolean send(OutboxMessage mesaj) {
        try {
            // get(): Kafka "yazdım" diyene kadar bekle. Beklemezsek gitmemiş olayı gitti diye işaretlerdik
            kafkaTemplate.send(KafkaConfig.ORDER_EVENTS_TOPIC, orderId(mesaj), mesaj.payload()).get();
            return true;
        } catch (KafkaException | ExecutionException e) {
            log.warn("Kafka'ya gönderilemedi, olaylar outbox'ta bekliyor: eventId={}, hata={}",
                    mesaj.eventId(), e.toString());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();   // uygulama kapanıyor
            return false;
        }
    }

    // KEY: aynı key hep aynı partition'a gider, sıra da sadece partition içinde korunur.
    // Verilmezse hata çıkmaz ama aynı siparişin olayları farklı parçalara dağılıp karışabilir
    private String orderId(OutboxMessage mesaj) {
        return jsonMapper.readTree(mesaj.payload()).required("data").required("orderId").asString();
    }
}