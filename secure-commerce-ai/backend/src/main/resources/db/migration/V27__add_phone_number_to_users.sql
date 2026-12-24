-- V27__add_phone_number_to_users.sql
-- Add phone_number column to users table for customer and seller accounts

ALTER TABLE users ADD COLUMN IF NOT EXISTS phone_number VARCHAR(30);

COMMENT ON COLUMN users.phone_number IS 'Contact phone number for customer or seller account';
