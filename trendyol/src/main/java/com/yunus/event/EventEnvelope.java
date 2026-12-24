package com.yunus.event;

import java.time.Instant;
import java.util.UUID;

public record EventEnvelope(
        UUID eventId,
        String eventType,
        int version,
        Instant occurredAt,
        Object data
) {

    public static final int CURRENT_VERSION = 1;
}