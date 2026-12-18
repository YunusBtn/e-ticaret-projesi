
CREATE INDEX idx_orders_user_id_created_at
    ON trendyol.orders (user_id, created_at DESC);

CREATE INDEX idx_order_items_order_id
    ON trendyol.order_items (order_id);

CREATE INDEX idx_notifications_user_id_created_at
    ON trendyol.notifications (user_id, created_at DESC);