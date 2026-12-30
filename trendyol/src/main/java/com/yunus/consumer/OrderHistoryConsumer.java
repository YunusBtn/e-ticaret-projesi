package com.yunus.consumer;

import com.yunus.config.KafkaConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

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
