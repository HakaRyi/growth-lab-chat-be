-- Existing invitations have no proof of transport acceptance. Never backfill SENT.
ALTER TABLE project_invitations
    ADD COLUMN email_status varchar(24) NOT NULL DEFAULT 'UNKNOWN',
    ADD COLUMN email_attempt_count integer NOT NULL DEFAULT 0,
    ADD COLUMN email_queued_at timestamptz,
    ADD COLUMN last_email_attempt_at timestamptz,
    ADD COLUMN smtp_accepted_at timestamptz,
    ADD COLUMN email_error_code varchar(64),
    ADD CONSTRAINT ck_invitation_email_status
        CHECK (email_status IN ('UNKNOWN', 'QUEUED', 'SENDING', 'SMTP_ACCEPTED', 'FAILED', 'CANCELLED')),
    ADD CONSTRAINT ck_invitation_email_attempt_count CHECK (email_attempt_count >= 0);

-- The invitation row is the durable outbox. Tokens are minted only when claiming work;
-- no raw invitation token or message body is persisted or logged.
CREATE INDEX ix_invitation_email_queue ON project_invitations (email_queued_at, id)
    WHERE email_status = 'QUEUED';
CREATE INDEX ix_invitation_email_inflight ON project_invitations (last_email_attempt_at, id)
    WHERE email_status = 'SENDING';

CREATE TABLE invitation_email_attempts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    invitation_id uuid NOT NULL REFERENCES project_invitations(id) ON DELETE RESTRICT,
    attempt_number integer NOT NULL CHECK (attempt_number > 0),
    status varchar(24) NOT NULL CHECK (status IN ('SENDING', 'SMTP_ACCEPTED', 'FAILED', 'UNKNOWN', 'CANCELLED')),
    started_at timestamptz NOT NULL,
    completed_at timestamptz,
    error_code varchar(64),
    message_id text,
    CONSTRAINT uq_invitation_email_attempt UNIQUE (invitation_id, attempt_number),
    CONSTRAINT ck_invitation_email_attempt_completion CHECK (
        (status = 'SENDING' AND completed_at IS NULL) OR (status <> 'SENDING' AND completed_at IS NOT NULL))
);

-- Audit data is served by the backend after project-owner authorization.
-- Match the existing Supabase tables: no direct anonymous/authenticated API access.
ALTER TABLE invitation_email_attempts ENABLE ROW LEVEL SECURITY;
