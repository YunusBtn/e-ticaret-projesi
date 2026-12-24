package com.yunus.outbox;

import com.yunus.event.EventEnvelope;
import com.yunus.event.OrderEvent;
import com.yunus.repository.OutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Component
@RequiredArgsConstructor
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

        outboxRepository.save(zarf.eventId(), zarf.eventType(), json);
    }
}