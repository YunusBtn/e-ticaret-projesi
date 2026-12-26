package com.yunus.outbox;

import com.yunus.config.RequestIdFilter;
import com.yunus.event.EventEnvelope;
import com.yunus.event.OrderEvent;
import com.yunus.repository.OutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * NE İŞE YARAR? Sipariş olayını mesaja çevirip outbox tablosuna yazar.
 * <p>
 * HANGİ SORUN? Sipariş ile mesaj aynı transaction'da kaydedilir: ya ikisi de olur ya hiçbiri.
 * <p>
 * BAĞLANTILARI: OrderServiceImpl olayı yayınlar -> bu sınıf -> OutboxRepository. Sonra OutboxRelay gönderir.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OutboxWriter {

    private final OutboxRepository outboxRepository;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void write(OrderEvent event) {

        EventEnvelope zarf = new EventEnvelope(
                UUID.randomUUID(),
                OrderEvent.typeOf(event),
                EventEnvelope.CURRENT_VERSION,
                Instant.now(clock),
                event);

        String json = jsonMapper.writeValueAsString(zarf);

        // requestId'yi okuyabileceğimiz son yer burası: @EventListener, isteği işleyen thread'de çalışır.
        // Relay ve consumer başka thread'lerde olduğu için onların MDC'sinde bu değer yok.
        // Zamanlanmış işte (OrderTimeoutJob) HTTP isteği olmadığı için null döner, bu normal
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);

        outboxRepository.save(zarf.eventId(), zarf.eventType(), json, requestId);

        // Yolculuğun ilk satırı. requestId'yi yazmıyoruz: logging.pattern.level onu her satıra kendisi ekliyor
        log.info("Mesaj outbox'a yazıldı: eventType={}, eventId={}", zarf.eventType(), zarf.eventId());
    }
}