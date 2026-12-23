ALTER TABLE accounts
    ADD COLUMN IF NOT EXISTS failed_login_attempts integer NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS locked_until timestamptz,
    ADD COLUMN IF NOT EXISTS last_failed_login_at timestamptz,
    ADD COLUMN IF NOT EXISTS google_subject varchar(255);

ALTER TABLE refresh_sessions
    ADD COLUMN IF NOT EXISTS user_agent text,
    ADD COLUMN IF NOT EXISTS ip_address varchar(64),
    ADD COLUMN IF NOT EXISTS last_used_at timestamptz;

CREATE UNIQUE INDEX IF NOT EXISTS uq_accounts_google_subject
    ON accounts (google_subject) WHERE google_subject IS NOT NULL;

CREATE INDEX IF NOT EXISTS ix_refresh_sessions_account_all
    ON refresh_sessions (account_id, issued_at DESC);
