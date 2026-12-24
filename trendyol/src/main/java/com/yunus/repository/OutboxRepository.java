package com.yunus.repository;

import com.yunus.outbox.OutboxMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class OutboxRepository {

    private final JdbcTemplate jdbcTemplate;

    public void save(UUID eventId, String eventType, String payload) {
        jdbcTemplate.update("""
                insert into trendyol.outbox_events (event_id, event_type, payload)
                values (?, ?, cast(? as jsonb))
                """, eventId, eventType, payload);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<OutboxMessage> lockUnpublished(int limit) {
        return jdbcTemplate.query("""
                        select id, event_id, event_type, payload::text as payload
                        from trendyol.outbox_events
                        where published_at is null
                        order by id
                        limit ?
                        for update skip locked
                        """,
                (rs, satirNo) -> new OutboxMessage(
                        rs.getLong("id"),
                        rs.getObject("event_id", UUID.class),
                        rs.getString("event_type"),
                        rs.getString("payload")),
                limit);
    }

    public void markPublished(long id) {
        jdbcTemplate.update(
                "update trendyol.outbox_events set published_at = localtimestamp where id = ?", id);
    }
}