ALTER TABLE orders
    ADD COLUMN idempotency_key VARCHAR(64) NULL,
    ADD CONSTRAINT uk_orders_user_idempotency UNIQUE (user_id, idempotency_key);