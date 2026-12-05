-- Move usernames and password hashes out of Fuel Log into the shared accounts schema.
-- Run as a database administrator on a server that already has Fuel Log data, in the Fuel Log
-- schema (e.g. `mysql fuel_log < 005-shared-accounts.sql`), after taking a backup and before
-- deploying the matching release. Account ids are kept, so all existing data stays linked.
-- Assumes the accounts schema is named `auth` (the `auth_database` config default).

-- First run database/auth-schema.sql, then this file.

INSERT INTO auth.users (id, username, password_hash)
SELECT id, username, password_hash FROM users
ON DUPLICATE KEY UPDATE username = VALUES(username), password_hash = VALUES(password_hash);

RENAME TABLE users TO profiles;
-- `id` keeps its AUTO_INCREMENT flag (foreign keys reference it); the app always inserts explicit ids.
ALTER TABLE profiles
    DROP INDEX users_username,
    DROP COLUMN username,
    DROP COLUMN password_hash;
