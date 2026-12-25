CREATE TABLE trendyol.processed_messages
(
    event_id     UUID         NOT NULL,
    consumer     VARCHAR(100) NOT NULL,
    processed_at TIMESTAMP(6) NOT NULL DEFAULT LOCALTIMESTAMP,
    CONSTRAINT processed_messages_pkey PRIMARY KEY (event_id, consumer)
);

ALTER TABLE trendyol.notifications DROP CONSTRAINT notifications_type_check;
ALTER TABLE trendyol.notifications ADD CONSTRAINT notifications_type_check
    CHECK (type IN ('ORDER_CREATED', 'ORDER_UPDATED', 'ORDER_DELETED',
                    'PAYMENT_SUCCESS', 'PAYMENT_FAILED', 'ORDER_SHIPPED',
                    'ORDER_CANCELLED', 'ORDER_DELIVERED'));