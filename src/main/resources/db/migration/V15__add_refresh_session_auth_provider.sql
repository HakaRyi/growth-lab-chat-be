ALTER TABLE refresh_sessions
    ADD COLUMN IF NOT EXISTS auth_provider varchar(20) NOT NULL DEFAULT 'EMAIL';
