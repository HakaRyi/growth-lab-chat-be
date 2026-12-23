ALTER TABLE accounts
    ADD COLUMN IF NOT EXISTS token_version bigint NOT NULL DEFAULT 0;
