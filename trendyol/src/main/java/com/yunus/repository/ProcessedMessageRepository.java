package com.yunus.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class ProcessedMessageRepository {

    private final JdbcTemplate jdbcTemplate;

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean markProcessed(UUID eventId, String consumer) {
        int eklenenSatir = jdbcTemplate.update("""
                insert into trendyol.processed_messages (event_id, consumer)
                values (?, ?)
                on conflict (event_id, consumer) do nothing
                """, eventId, consumer);
        return eklenenSatir == 1;
    }

    public int deleteProcessedBefore(LocalDateTime sinir) {
        return jdbcTemplate.update("delete from trendyol.processed_messages where processed_at < ?", sinir);
    }


}