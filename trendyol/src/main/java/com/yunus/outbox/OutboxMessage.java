package com.yunus.outbox;

import java.util.UUID;

public record OutboxMessage(
        long id,
        UUID eventId,
        String eventType,
        String payload


) {
}
