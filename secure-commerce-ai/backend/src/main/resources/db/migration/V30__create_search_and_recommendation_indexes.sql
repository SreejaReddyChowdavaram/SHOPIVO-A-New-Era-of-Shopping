-- V30__create_search_and_recommendation_indexes.sql
-- Flyway Migration: Version 30
-- Advanced Product Search and Discovery + Recommendation Engine Indexes and Tracking

-- 1. Enable pg_trgm for fuzzy matching if supported (guarded for non-superuser environments)
DO $$
BEGIN
    CREATE EXTENSION IF NOT EXISTS pg_trgm;
EXCEPTION WHEN OTHERS THEN
    -- Ignore error if current database user lacks SUPERUSER privilege
    NULL;
END $$;

-- 2. Full-text search index on products (name and description)
CREATE INDEX IF NOT EXISTS idx_products_fts ON products USING gin(to_tsvector('english', name || ' ' || COALESCE(description, '')));

-- 3. Trigram fuzzy search index on product name if pg_trgm extension is active
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pg_trgm') THEN
        EXECUTE 'CREATE INDEX IF NOT EXISTS idx_products_name_trgm ON products USING gin (name gin_trgm_ops)';
    END IF;
EXCEPTION WHEN OTHERS THEN
    NULL;
END $$;

-- 4. Multi-column composite indexes for catalog filtering, sorting and recommendations
CREATE INDEX IF NOT EXISTS idx_products_status_category_price ON products(status, category_id, price);
CREATE INDEX IF NOT EXISTS idx_products_status_stock ON products(status, stock_quantity);
CREATE INDEX IF NOT EXISTS idx_products_status_created ON products(status, created_at DESC);

-- 5. Search queries log for search suggestions, analytics, and zero-result tracking
CREATE TABLE IF NOT EXISTS search_queries (
    id BIGSERIAL PRIMARY KEY,
    query VARCHAR(255) NOT NULL,
    normalized_query VARCHAR(255) NOT NULL,
    user_id BIGINT,
    result_count INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_search_queries_normalized ON search_queries(normalized_query);
CREATE INDEX IF NOT EXISTS idx_search_queries_created ON search_queries(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_search_queries_user ON search_queries(user_id);

-- 6. Recommendation interactions table for tracking impressions, clicks and conversions
CREATE TABLE IF NOT EXISTS recommendation_interactions (
    id BIGSERIAL PRIMARY KEY,
    recommendation_type VARCHAR(50) NOT NULL,
    product_id BIGINT NOT NULL,
    user_id BIGINT,
    interaction_type VARCHAR(30) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_rec_interact_type_prod ON recommendation_interactions(recommendation_type, product_id);
CREATE INDEX IF NOT EXISTS idx_rec_interact_created ON recommendation_interactions(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_rec_interact_user ON recommendation_interactions(user_id);
