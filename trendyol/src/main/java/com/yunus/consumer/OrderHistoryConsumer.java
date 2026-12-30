package com.yunus.consumer;

import com.yunus.config.KafkaConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * NE İŞE YARAR? Kafka'daki sipariş olaylarını okuyup log'a yazar: Kafka'nın çalıştığını gözle görmek için küçük bir örnek.
 * <p>
 * HANGİ SORUN? Gerçek bir projede bunun yerinde rapor, stok ya da analiz servisi olurdu.
 * <p>
 * BAĞLANTILARI: KafkaOutboxRelay -> Kafka -> bu sınıf. NotificationConsumer ve EmailConsumer'dan farkı:
 * okuduğu olay silinmez, başka bir grup aynı olayları baştan okuyabilir.
 * <p>
 * Sadece log yazdığı için aynı olay iki kez gelse ya da olaylar baştan okunsa zararı yok.
 * Veritabanına yazsaydı processed_messages gerekirdi; e-posta gönderseydi baştan okumak müşterilere eskileri yeniden yollardı.
 * <p>
 * Hata alırsa burada yakalamıyoruz: catch edip log yazsaydık KafkaConfig'teki tekrar deneme ve DLT hiç çalışmazdı.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OrderHistoryConsumer {

    public static final String GROUP = "order-history";

    private final JsonMapper jsonMapper;

    // groupId: "nerede kaldım?" bilgisi bu ada kayıtlıdır. Adı değiştirirsen Kafka seni yeni bir okuyucu sanar, baştan başlarsın.
    // Aynı adı kullanan iki farklı iş olayları PAYLAŞIR, ikisi de eksik görür
    @KafkaListener(id = GROUP, groupId = GROUP, topics = KafkaConfig.ORDER_EVENTS_TOPIC)
    public void consume(ConsumerRecord<String, String> kayit) {
        String eventType = jsonMapper.readTree(kayit.value()).required("eventType").asString();

        log.info("Kafka'dan okundu: siparis={}, olay={}, partition={}, offset={}",
                kayit.key(), eventType, kayit.partition(), kayit.offset());
    }
}