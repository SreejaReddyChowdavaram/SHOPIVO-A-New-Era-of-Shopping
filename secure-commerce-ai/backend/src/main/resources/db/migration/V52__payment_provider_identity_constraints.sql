-- V52__payment_provider_identity_constraints.sql
-- One provider order and one provider payment belong to exactly one row in payments.
--
-- Additive only. If this fails with "could not create unique index", one provider payment is already
-- recorded against more than one order. Do not delete rows to get past it; reconcile them first:
--   SELECT provider_payment_id, array_agg(order_id) FROM payments
--   WHERE provider_payment_id IS NOT NULL GROUP BY 1 HAVING COUNT(*) > 1;
--   SELECT provider_order_id, array_agg(order_id) FROM payments
--   WHERE provider_order_id IS NOT NULL GROUP BY 1 HAVING COUNT(*) > 1;

CREATE UNIQUE INDEX uk_payments_provider_payment_id ON payments(provider_payment_id);
CREATE UNIQUE INDEX uk_payments_provider_order_id ON payments(provider_order_id);

-- Optimistic lock: a stale reader (status polling, QR cancellation, expiry sweep) cannot overwrite a confirmation.
ALTER TABLE payments ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
