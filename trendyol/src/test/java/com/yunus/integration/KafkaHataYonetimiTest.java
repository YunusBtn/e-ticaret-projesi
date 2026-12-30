package com.yunus.integration;

import com.yunus.config.KafkaConfig;
import com.yunus.consumer.DeadLetterTopicConsumer;
import com.yunus.consumer.OrderHistoryConsumer;
import com.yunus.support.AbstractIntegrationTest;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.MessageListener;
import org.springframework.kafka.listener.MessageListenerContainer;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Uygulamanın kendi listener fabrikasını kullanıyoruz: yani sınanan şey KafkaConfig'teki gerçek hata ayarı.
// Her test kendi rastgele topic'inde çalışır, birbirini etkilemez
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Kafka hata yönetimi: bekleyerek dener, olmazsa DLT'ye koyar, sonrakine geçer")
class KafkaHataYonetimiTest extends AbstractIntegrationTest {

    @Autowired ConcurrentKafkaListenerContainerFactory<String, String> listenerFactory;
    @Autowired ConsumerFactory<String, String> consumerFactory;
    @Autowired KafkaTemplate<String, String> kafkaTemplate;
    @Autowired KafkaListenerEndpointRegistry listenerRegistry;
    @Autowired JsonMapper jsonMapper;

    private final List<String> denemeler = new CopyOnWriteArrayList<>();   // listener'a gelen her olay, tekrarlar dahil
    private String topic;
    private ConcurrentMessageListenerContainer<String, String> dinleyici;

    @BeforeEach
    void hazirla() {
        topic = "test-" + UUID.randomUUID();
    }

    @AfterEach
    void durdur() {
        if (dinleyici != null) {
            dinleyici.stop();
        }
    }

    private void dinle(MessageListener<String, String> is) {
        dinleyici = listenerFactory.createContainer(topic);
        dinleyici.getContainerProperties().setGroupId(topic);
        dinleyici.getContainerProperties().setMessageListener((MessageListener<String, String>) kayit -> {
            denemeler.add(kayit.value());
            is.onMessage(kayit);
        });
        dinleyici.start();
    }

    // Aynı key: ikisi de aynı partition'da, yani ikincisi birincinin bitmesini bekler
    private void gonder(String... olaylar) {
        for (String olay : olaylar) {
            kafkaTemplate.send(topic, "42", olay).join();
        }
    }

    private List<String> dlttekiler() {
        List<String> bulunan = new ArrayList<>();
        try (Consumer<String, String> okuyucu = consumerFactory.createConsumer("dlt-" + UUID.randomUUID(), null)) {
            okuyucu.subscribe(List.of(topic + "-dlt"));
            for (int i = 0; i < 50 && bulunan.isEmpty(); i++) {   // en fazla 10 saniye
                for (ConsumerRecord<String, String> kayit : okuyucu.poll(Duration.ofMillis(200))) {
                    bulunan.add(kayit.value());
                }
            }
        }
        return bulunan;
    }

    @Test
    @DisplayName("geçici hata: üçüncü denemede düzelirse olay işlenir, sıra bozulmaz")
    void geciciHata_tekrarDenenir() {
        gonder("bir", "iki");
        dinle(kayit -> {
            if (kayit.value().equals("bir") && denemeler.size() < 3) {
                throw new IllegalStateException("veritabanına ulaşılamadı");
            }
        });

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(denemeler).containsExactly("bir", "bir", "bir", "iki"));
    }

    @Test
    @DisplayName("düzelmeyen hata: 1 + 3 deneme, sonra DLT; arkasındaki olay takılı kalmaz")
    void surekliHata_dltyeGider() {
        gonder("hatali", "saglam");
        dinle(kayit -> {
            if (kayit.value().equals("hatali")) {
                throw new IllegalStateException("hep hata");
            }
        });

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(denemeler).containsExactly("hatali", "hatali", "hatali", "hatali", "saglam"));
        assertThat(dlttekiler()).containsExactly("hatali");
    }

    @Test
    @DisplayName("bozuk JSON: beklemenin faydası yok, tek denemede DLT")
    void bozukJson_hemenDltye() {
        gonder("bu json değil", "{}");
        dinle(kayit -> jsonMapper.readTree(kayit.value()));

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(denemeler).containsExactly("bu json değil", "{}"));
        assertThat(dlttekiler()).containsExactly("bu json değil");
    }

    @Test
    @DisplayName("gerçek akış: OrderHistoryConsumer'ın işleyemediği olay DLT'ye düşer ve ERROR log'u yazılır")
    void dltyeDusenOlay_haberVerilir(CapturedOutput log) {
        MessageListenerContainer siparisGecmisi = listenerRegistry.getListenerContainer(OrderHistoryConsumer.GROUP);
        MessageListenerContainer dltUyarisi = listenerRegistry.getListenerContainer(DeadLetterTopicConsumer.GROUP);
        assertThat(dltUyarisi).as("@KafkaListener unutulmuş").isNotNull();
        String key = "bozuk-" + UUID.randomUUID();
        siparisGecmisi.start();
        dltUyarisi.start();
        try {
            kafkaTemplate.send(KafkaConfig.ORDER_EVENTS_TOPIC, key, "bu json değil").join();

            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(log.getOut())
                    .contains("DLT'ye olay düştü: siparis=" + key + ", işleyemeyen=order-history, hata=tools.jackson."));
        } finally {
            siparisGecmisi.stop();
            dltUyarisi.stop();
        }
    }
}