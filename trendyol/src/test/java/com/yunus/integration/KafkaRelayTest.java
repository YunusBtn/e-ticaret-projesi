package com.yunus.integration;

import com.yunus.config.KafkaConfig;
import com.yunus.consumer.OrderHistoryConsumer;
import com.yunus.event.OrderEvent;
import com.yunus.outbox.KafkaOutboxRelay;
import com.yunus.outbox.OutboxRelay;
import com.yunus.repository.OutboxRepository;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Kafka'da olaylar silinmediği için testler birbirinin olaylarını görür: her test kendi rastgele sipariş numarasına bakar
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Kafka relay: olaylar sırayla Kafka'ya taşınır (gerçek PostgreSQL + Kafka)")
class KafkaRelayTest extends AbstractIntegrationTest {

    @Autowired KafkaOutboxRelay kafkaRelay;
    @Autowired OutboxRelay rabbitRelay;
    @Autowired OutboxRepository outboxRepository;
    @Autowired ApplicationEventPublisher eventPublisher;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired ConsumerFactory<String, String> consumerFactory;
    @Autowired KafkaListenerEndpointRegistry listenerRegistry;

    private long siparisId;

    @BeforeEach
    void hazirla() {
        temizle();
        siparisId = ThreadLocalRandom.current().nextLong(1_000_000, Long.MAX_VALUE);
    }

    @AfterEach
    void temizle() {
        jdbcTemplate.update("delete from trendyol.outbox_events");
    }

    private void yayinla(OrderEvent olay) {
        transactionTemplate.executeWithoutResult(durum -> eventPublisher.publishEvent(olay));
    }

    private void siparisinOlaylari() {
        yayinla(new OrderEvent.Created(siparisId, 7L, new BigDecimal("99.90")));
        yayinla(new OrderEvent.Paid(siparisId, 7L, new BigDecimal("99.90")));
        yayinla(new OrderEvent.Shipped(siparisId, 7L));
        yayinla(new OrderEvent.Delivered(siparisId, 7L));
    }

    // Hiç kullanılmamış bir grup adıyla topic'i BAŞTAN okur, bu testin siparişine ait olanları döner
    private List<ConsumerRecord<String, String>> bastanOku(int beklenen) {
        List<ConsumerRecord<String, String>> bulunan = new ArrayList<>();
        try (Consumer<String, String> okuyucu = consumerFactory.createConsumer("test-" + UUID.randomUUID(), null)) {
            okuyucu.subscribe(List.of(KafkaConfig.ORDER_EVENTS_TOPIC));
            for (int i = 0; i < 75 && bulunan.size() < beklenen; i++) {   // en fazla 15 saniye
                okuyucu.poll(Duration.ofMillis(200)).forEach(kayit -> {
                    if (String.valueOf(siparisId).equals(kayit.key())) {
                        bulunan.add(kayit);
                    }
                });
            }
        }
        return bulunan;
    }

    @Test
    @DisplayName("bir siparişin olayları aynı partition'da ve yazıldıkları sırada; ikinci turda tekrar gitmez")
    void siraKorunur() {
        siparisinOlaylari();

        assertThat(kafkaRelay.publishBatch()).isEqualTo(4);
        assertThat(kafkaRelay.publishBatch()).isZero();

        List<ConsumerRecord<String, String>> olaylar = bastanOku(4);
        assertThat(olaylar).extracting(ConsumerRecord::partition).containsOnly(olaylar.getFirst().partition());
        assertThat(olaylar).extracting(kayit -> kayit.value().replaceAll(".*\"(order\\.\\w+)\".*", "$1"))
                .containsExactly(OrderEvent.CREATED, OrderEvent.PAID, OrderEvent.SHIPPED, OrderEvent.DELIVERED);
    }

    @Test
    @DisplayName("okunan olay silinmez: ikinci grup aynı olayları baştan okur")
    void okununcaSilinmez() {
        siparisinOlaylari();
        kafkaRelay.publishBatch();

        assertThat(bastanOku(4)).hasSize(4);
        assertThat(bastanOku(4)).hasSize(4);
    }

    @Test
    @DisplayName("RabbitMQ ve Kafka birbirini beklemez: birinin gönderdiği diğerinde hâlâ bekliyordur")
    void ikiRelayBagimsiz() {
        yayinla(new OrderEvent.Shipped(siparisId, 7L));

        assertThat(kafkaRelay.publishBatch()).isEqualTo(1);
        assertThat(rabbitRelay.publishBatch()).isEqualTo(1);
    }

    @Test
    @DisplayName("RabbitMQ relay'inin o an kilitlediği olay atlanmaz: atlansaydı arkasındaki öne geçerdi")
    void kilitliOlayAtlanmaz() {
        siparisinOlaylari();

        transactionTemplate.executeWithoutResult(durum -> {
            assertThat(outboxRepository.lockUnpublished(1)).hasSize(1);   // RabbitMQ relay'i ilk satırla meşgul

            // supplyAsync: Kafka relay'i gibi başka bir veritabanı bağlantısından bak
            assertThat(CompletableFuture.supplyAsync(() -> outboxRepository.findUnpublishedToKafka(10)).join()).hasSize(4);
        });
    }

    @Test
    @DisplayName("@KafkaListener çalışıyor: olay log'a düşer")
    void listenerOkur(CapturedOutput log) {
        yayinla(new OrderEvent.Paid(siparisId, 7L, BigDecimal.TEN));
        kafkaRelay.publishBatch();

        MessageListenerContainer dinleyici = listenerRegistry.getListenerContainer(OrderHistoryConsumer.GROUP);
        assertThat(dinleyici).as("@KafkaListener unutulmuş").isNotNull();
        dinleyici.start();
        try {
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                    assertThat(log.getOut()).contains("Kafka'dan okundu: siparis=" + siparisId + ", olay=order.paid"));
        } finally {
            dinleyici.stop();
        }
    }
}