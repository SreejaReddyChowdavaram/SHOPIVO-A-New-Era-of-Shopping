-- V19 stored a refund status the application has never known. Reading that row failed every page that
-- lists refunds. REFUNDED is the documented final state (see V17).
UPDATE refunds SET refund_status = 'REFUNDED' WHERE refund_status = 'COMPLETED';
