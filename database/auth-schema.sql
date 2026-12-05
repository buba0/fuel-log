-- Shared accounts schema. Several applications can sign people in against this one table,
-- so it holds only identity: no application settings. Each app keeps its own per-account
-- profile keyed by `users.id` (Fuel Log: `profiles.id`).
--
-- Run once as a database administrator, then grant each application account only what it needs
-- (replace APP_HOST with the application's address):
--   Fuel Log (registers and signs in):
--     GRANT SELECT, INSERT, UPDATE (password_hash) ON auth.users TO 'fuel_log'@'APP_HOST';
--   A read-only consumer:
--     GRANT SELECT (id, username, password_hash) ON auth.users TO 'other_app'@'APP_HOST';

CREATE DATABASE IF NOT EXISTS auth CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS auth.users (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    username VARCHAR(48) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY users_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
