package com.yunus.consumer;

import com.yunus.config.KafkaConfig;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * NE İŞE YARAR? İşlenemeyip DLT'ye düşen her olay için ERROR log'u yazar.
 * <p>
 * HANGİ SORUN? DLT'ye kimse bakmazsa oradaki olay kaybolmuş sayılır.
 * <p>
 * BAĞLANTILARI: KafkaConfig'teki hata yönetimi olayı DLT'ye koyar -> bu sınıf haber verir.
 * DeadLetterCheckJob'ın Kafka'daki eşi. Fark: RabbitMQ'da kuyruğu sadece sayıyorduk, çünkü okusak mesaj silinirdi.
 * Kafka'da okumak silmez, o yüzden doğrudan dinleyebiliyoruz; olay incelenmek üzere DLT'de kalır.
 */
@Component
@Slf4j
public class DeadLetterTopicConsumer {

    public static final String GROUP = "order-events-dlt-alert";

    // İçeriği log'a yazmıyoruz: olayda müşteri bilgisi olabilir. Partition ve offset ile Kafka'dan bulunur.
    // required = false: başlık eksikse bu metot hata vermesin, uyarının kendisi kaybolmasın
    @KafkaListener(id = GROUP, groupId = GROUP, topics = KafkaConfig.ORDER_EVENTS_DLT)
    public void warn(ConsumerRecord<String, String> kayit,
                     @Header(name = KafkaHeaders.DLT_ORIGINAL_CONSUMER_GROUP, required = false) String grup,
                     @Header(name = KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN, required = false) String hata) {
        // error: bir insanın bakması gerekiyor
        log.error("DLT'ye olay düştü: siparis={}, işleyemeyen={}, hata={}, dltPartition={}, dltOffset={}",
                kayit.key(), grup, hata, kayit.partition(), kayit.offset());
    }
}