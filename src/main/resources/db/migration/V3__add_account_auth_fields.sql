ALTER TABLE accounts
    ADD COLUMN email_verified boolean NOT NULL DEFAULT true;

ALTER TABLE accounts
    ADD COLUMN provider VARCHAR(20) NOT NULL DEFAULT 'SELF';

ALTER TABLE accounts
    ADD CONSTRAINT chk_accounts_provider
        CHECK (provider IN ('SELF', 'GOOGLE', 'GITHUB'));