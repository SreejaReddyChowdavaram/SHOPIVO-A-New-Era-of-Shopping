-- ============================================================================
-- Flyway Migration: V29__create_inventory_events_table.sql
-- Description: Immutable inventory movement audit trail and double-restoration guard
-- ============================================================================

CREATE TABLE IF NOT EXISTS inventory_events (
    id BIGSERIAL PRIMARY KEY,
    product_id BIGINT NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    quantity_change INT NOT NULL,
    previous_stock INT NOT NULL,
    new_stock INT NOT NULL,
    reference_id VARCHAR(100),
    reference_type VARCHAR(50),
    actor_id BIGINT,
    actor_role VARCHAR(30),
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_inv_events_product FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_inv_events_product ON inventory_events(product_id);
CREATE INDEX IF NOT EXISTS idx_inv_events_ref ON inventory_events(reference_type, reference_id);
CREATE INDEX IF NOT EXISTS idx_inv_events_created ON inventory_events(created_at);
