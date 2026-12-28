package com.yunus.repository;

import com.yunus.outbox.OutboxMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * NE İŞE YARAR? outbox_events tablosuyla konuşur: mesajı yazar, bekleyenleri okur, gönderileni işaretler, eskiyi siler.
 * <p>
 * BAĞLANTILARI: OutboxWriter save(...) ile yazar; OutboxRelay lockUnpublished(...) ile okur, markPublished(...) ile işaretler.
 * MessageCleanupJob eskileri siler, OutboxCheckJob gönderilemeyenleri sayar.
 */
@Repository
@RequiredArgsConstructor
public class OutboxRepository {

    private final JdbcTemplate jdbcTemplate;

    /** @param requestId mesajı doğuran isteğin takip numarası; istek yoksa null */
    public void save(UUID eventId, String eventType, String payload, String requestId) {
        jdbcTemplate.update("""
                insert into trendyol.outbox_events (event_id, event_type, payload, request_id)
                values (?, ?, cast(? as jsonb), ?)
                """, eventId, eventType, payload, requestId);
    }

    // for update skip locked: satırı kilitle, başka kopyanın kilitlediğini beklemeden atla (aynı mesaj iki kez gitmesin).
    // MANDATORY: kilit transaction bitince kalkar; transaction yoksa kilit de anlamsız olur, o yüzden hata ver
    @Transactional(propagation = Propagation.MANDATORY)
    public List<OutboxMessage> lockUnpublished(int limit) {
        return jdbcTemplate.query("""
                        select id, event_id, event_type, payload::text as payload, request_id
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
                        rs.getString("payload"),
                        rs.getString("request_id")),
                limit);
    }

    public void markPublished(long id) {
        jdbcTemplate.update(
                "update trendyol.outbox_events set published_at = localtimestamp where id = ?", id);
    }

    // DİKKAT: created_at değil published_at. RabbitMQ günlerce kapalı kalırsa eski ama GÖNDERİLMEMİŞ mesajlar olur.
    // Onların published_at'i null; null ile karşılaştırma doğru sayılmaz, bu yüzden silinmezler
    public int deletePublishedBefore(LocalDateTime sinir) {
        return jdbcTemplate.update("delete from trendyol.outbox_events where published_at < ?", sinir);
    }

    public int countUnpublishedBefore(LocalDateTime sinir) {
        return jdbcTemplate.queryForObject("""
                select count(*) from trendyol.outbox_events
                where published_at is null and created_at < ?
                """, Integer.class, sinir);
    }
}