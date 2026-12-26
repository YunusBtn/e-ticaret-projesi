package com.yunus.integration;

import com.yunus.config.RabbitMqConfig;
import com.yunus.config.RequestIdFilter;
import com.yunus.event.OrderEvent;
import com.yunus.outbox.OutboxRelay;
import com.yunus.repository.OutboxRepository;
import com.yunus.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Outbox relay: bekleyen mesajlar RabbitMQ'ya taşınır (gerçek PostgreSQL + RabbitMQ)")
class OutboxRelayTest extends AbstractIntegrationTest {

    private static final long BEKLEME_MS = 5_000;

    @Autowired OutboxRelay outboxRelay;
    @Autowired OutboxRepository outboxRepository;
    @Autowired ApplicationEventPublisher eventPublisher;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired RabbitTemplate rabbitTemplate;
    @Autowired AmqpAdmin amqpAdmin;
    @Autowired JsonMapper jsonMapper;

    @BeforeEach
    @AfterEach
    void temizle() {
        jdbcTemplate.update("delete from trendyol.outbox_events");
        amqpAdmin.purgeQueue(RabbitMqConfig.NOTIFICATION_QUEUE);
    }

    private void yayinla(OrderEvent olay) {
        transactionTemplate.executeWithoutResult(durum -> eventPublisher.publishEvent(olay));
    }

    private Message kuyruktanAl() {
        return rabbitTemplate.receive(RabbitMqConfig.NOTIFICATION_QUEUE, BEKLEME_MS);
    }

    private long siparisId(Message mesaj) {
        return jsonMapper.readTree(mesaj.getBody()).path("data").path("orderId").asLong();
    }

    private int bekleyenSayisi() {
        return jdbcTemplate.queryForObject(
                "select count(*) from trendyol.outbox_events where published_at is null", Integer.class);
    }

    @Test
    @DisplayName("mesaj JSON olarak kuyruğa gider, gönderildi işaretlenir, ikinci turda tekrar gitmez")
    void mesajGider_veIsaretlenir() {
        yayinla(new OrderEvent.Paid(42L, 7L, new BigDecimal("99.90")));
        String eventId = jdbcTemplate.queryForObject("select event_id::text from trendyol.outbox_events", String.class);

        assertThat(outboxRelay.publishBatch()).isEqualTo(1);

        Message mesaj = kuyruktanAl();
        assertThat(mesaj).isNotNull();
        assertThat(new String(mesaj.getBody(), StandardCharsets.UTF_8))
                .contains("\"order.paid\"", eventId, "99.90");
        assertThat(mesaj.getMessageProperties().getMessageId()).isEqualTo(eventId);
        assertThat(mesaj.getMessageProperties().getContentType()).isEqualTo("application/json");
        assertThat(mesaj.getMessageProperties().getReceivedRoutingKey()).isEqualTo(OrderEvent.PAID);
        assertThat(mesaj.getMessageProperties().getReceivedDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(mesaj.getMessageProperties().getHeaders()).doesNotContainKey("__TypeId__");

        assertThat(bekleyenSayisi()).isZero();
        assertThat(outboxRelay.publishBatch()).isZero();
    }

    @Test
    @DisplayName("50 mesaj, yazıldıkları sırayla gider")
    void siraKorunur() {
        List<Long> yazilan = LongStream.rangeClosed(1, 50).boxed().toList();
        yazilan.forEach(siparisId -> yayinla(new OrderEvent.Shipped(siparisId, 7L)));

        assertThat(outboxRelay.publishBatch()).isEqualTo(50);

        List<Long> gelen = yazilan.stream().map(i -> siparisId(kuyruktanAl())).toList();
        assertThat(gelen).isEqualTo(yazilan);
    }

    @Test
    @DisplayName("hiçbir kuyruğa uymayan mesaj gönderildi sayılmaz, arkasındakini de engellemez")
    void yonlendirilemeyen_isaretlenmez() {
        outboxRepository.save(UUID.randomUUID(), "yanlis.etiket", "{}", null);
        yayinla(new OrderEvent.Paid(42L, 7L, BigDecimal.TEN));

        assertThat(outboxRelay.publishBatch()).isEqualTo(1);

        assertThat(kuyruktanAl().getMessageProperties().getReceivedRoutingKey()).isEqualTo(OrderEvent.PAID);
        assertThat(jdbcTemplate.queryForList(
                "select event_type from trendyol.outbox_events where published_at is null", String.class))
                .containsExactly("yanlis.etiket");
    }

    @Test
    @DisplayName("requestId mesajın header'ında gider; numarası olmayan mesajda header hiç olmaz")
    void requestId_headerdaGider() {
        outboxRepository.save(UUID.randomUUID(), OrderEvent.PAID, "{}", "a1b2c3d4");
        outboxRepository.save(UUID.randomUUID(), OrderEvent.PAID, "{}", null);

        assertThat(outboxRelay.publishBatch()).isEqualTo(2);

        assertThat(kuyruktanAl().getMessageProperties().getHeaders())
                .containsEntry(RequestIdFilter.HEADER, "a1b2c3d4");
        assertThat(kuyruktanAl().getMessageProperties().getHeaders())
                .doesNotContainKey(RequestIdFilter.HEADER);
    }

    @Test
    @DisplayName("SKIP LOCKED: başka bir kopyanın kilitlediği mesaj beklenmeden atlanır, iki kez gitmez")
    void kilitliMesaj_atlanir() {
        yayinla(new OrderEvent.Paid(42L, 7L, BigDecimal.TEN));

        transactionTemplate.executeWithoutResult(durum -> {
            assertThat(outboxRepository.lockUnpublished(10)).hasSize(1);

            int ikinciKopya = CompletableFuture.supplyAsync(outboxRelay::publishBatch)
                    .orTimeout(10, TimeUnit.SECONDS)
                    .join();
            assertThat(ikinciKopya).isZero();
        });

        assertThat(outboxRelay.publishBatch()).isEqualTo(1);
    }
}