package com.yunus.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class OutboxRepository {
    private final JdbcTemplate jdbcTemplate;


    public void save(UUID eventId, String eventType, String payload){

        jdbcTemplate.update("""
                insert into trendyol.outbox_events (event_id, event_type, payload)
                values (?, ?, cast(? as jsonb))
                """, eventId, eventType, payload);
    }
}
