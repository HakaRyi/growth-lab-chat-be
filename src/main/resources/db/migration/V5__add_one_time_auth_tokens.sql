ALTER TABLE accounts
    ADD COLUMN email_verification_token_hash varchar(128),
    ADD COLUMN email_verification_expires_at timestamptz,
    ADD COLUMN email_verification_used_at timestamptz,
    ADD COLUMN password_reset_token_hash varchar(128),
    ADD COLUMN password_reset_expires_at timestamptz,
    ADD COLUMN password_reset_used_at timestamptz;
