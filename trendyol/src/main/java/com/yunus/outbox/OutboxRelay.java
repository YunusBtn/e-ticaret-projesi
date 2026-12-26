package com.yunus.outbox;

import com.yunus.config.RabbitMqConfig;
import com.yunus.config.RequestIdFilter;
import com.yunus.repository.OutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * NE İŞE YARAR? outbox tablosunda bekleyen mesajları RabbitMQ'ya taşır.
 * <p>
 * HANGİ SORUN? RabbitMQ kapalıyken mesajlar kaybolmaz: "aldım" cevabı (confirm) gelmeden satır gönderildi sayılmaz.
 * <p>
 * BAĞLANTILARI: OutboxRelayJob saniyede bir çağırır -> OutboxRepository'den okur -> RabbitMQ -> NotificationConsumer.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OutboxRelay {

    public static final int BATCH_SIZE = 100;

    private static final long CONFIRM_TIMEOUT_SECONDS = 5;

    private final OutboxRepository outboxRepository;
    private final RabbitTemplate rabbitTemplate;

    @Transactional
    public int publishBatch() {
        List<OutboxMessage> bekleyenler = outboxRepository.lockUnpublished(BATCH_SIZE);
        if (bekleyenler.isEmpty()) {
            return 0;
        }

        Map<OutboxMessage, CorrelationData> gonderilenler = send(bekleyenler);

        waitForConfirms(gonderilenler);

        int ulasan = 0;
        for (Map.Entry<OutboxMessage, CorrelationData> giden : gonderilenler.entrySet()) {
            if (isDelivered(giden.getKey(), giden.getValue())) {
                outboxRepository.markPublished(giden.getKey().id());
                ulasan++;
            }
        }
        return ulasan;
    }

    private Map<OutboxMessage, CorrelationData> send(List<OutboxMessage> mesajlar) {
        Map<OutboxMessage, CorrelationData> gonderilenler = new LinkedHashMap<>();
        try {
            rabbitTemplate.invoke(kanal -> {
                for (OutboxMessage mesaj : mesajlar) {
                    CorrelationData takip = new CorrelationData(mesaj.eventId().toString());
                    kanal.send(RabbitMqConfig.ORDER_EXCHANGE, mesaj.eventType(), toAmqpMessage(mesaj), takip);
                    gonderilenler.put(mesaj, takip);
                }
                return null;
            });
        } catch (AmqpException e) {
            log.warn("RabbitMQ'ya ulaşılamadı, mesajlar outbox'ta bekliyor: {}", e.toString());
        }
        return gonderilenler;
    }

    private static Message toAmqpMessage(OutboxMessage mesaj) {
        Message amqpMesaji = MessageBuilder.withBody(mesaj.payload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding(StandardCharsets.UTF_8.name())
                .setMessageId(mesaj.eventId().toString())
                .build();

        // Takip numarası gövdeye (JSON) değil header'a: iş verisi değil, log takibi için.
        // HTTP'deki adla aynı (X-Request-Id). Tüketen taraf: RabbitMqConfig.requestIdCustomizer
        if (mesaj.requestId() != null) {
            amqpMesaji.getMessageProperties().setHeader(RequestIdFilter.HEADER, mesaj.requestId());
        }
        return amqpMesaji;
    }

    private static void waitForConfirms(Map<OutboxMessage, CorrelationData> gonderilenler) {
        CompletableFuture<?>[] onaylar = gonderilenler.values().stream()
                .map(CorrelationData::getFuture)
                .toArray(CompletableFuture[]::new);
        try {
            CompletableFuture.allOf(onaylar).get(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException | ExecutionException e) {
            log.warn("Bazı mesajların onayı gelmedi: {}", e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static boolean isDelivered(OutboxMessage mesaj, CorrelationData takip) {
        CompletableFuture<CorrelationData.Confirm> onay = takip.getFuture();
        if (!onay.isDone() || onay.isCompletedExceptionally() || !onay.join().ack()) {
            log.warn("Mesaj onaylanmadı, yeniden denenecek: eventId={}", mesaj.eventId());
            return false;
        }
        if (takip.getReturned() != null) {
            log.error("Mesaj hiçbir kuyruğa yönlendirilemedi: eventId={}, routingKey={}",
                    mesaj.eventId(), mesaj.eventType());
            return false;
        }
        return true;
    }
}