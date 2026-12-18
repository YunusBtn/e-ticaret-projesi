CREATE INDEX idx_orders_pending_created_at
ON trendyol.orders (created_at)
where status= 'PENDING';