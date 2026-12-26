package com.yunus.outbox;

import java.util.UUID;

/**
 * NE İŞE YARAR? outbox_events tablosundan okunan, gönderilmeyi bekleyen bir satırı taşır.
 * <p>
 * BAĞLANTILARI: OutboxRepository oluşturur, OutboxRelay gönderir.
 *
 * @param requestId mesajı doğuran HTTP isteğinin takip numarası; istek yoksa null (ör. OrderTimeoutJob)
 */
public record OutboxMessage(
        long id,
        UUID eventId,
        String eventType,
        String payload,
        String requestId
) {
}