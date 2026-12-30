ALTER TABLE trendyol.outbox_events
    ADD column kafka_published_at TIMESTAMP(6);

create index idx_outbox_events_kafka_unpublished
    ON trendyol.outbox_events (id)
    where kafka_published_at IS NULL;