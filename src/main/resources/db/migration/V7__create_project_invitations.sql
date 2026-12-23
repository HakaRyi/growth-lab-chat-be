CREATE TABLE project_invitations (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id          uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    account_id          uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    email               varchar(320) NOT NULL,
    role_code           varchar(20) NOT NULL DEFAULT 'MEMBER',
    token_hash          varchar(128) NOT NULL,
    status_code         varchar(20) NOT NULL DEFAULT 'PENDING',
    invited_by          uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    expires_at          timestamptz NOT NULL,
    responded_at        timestamptz,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT uq_project_invitations_token_hash UNIQUE (token_hash),
    CONSTRAINT ck_project_invitations_role CHECK (role_code IN ('MEMBER', 'ADMIN')),
    CONSTRAINT ck_project_invitations_status CHECK (status_code IN ('PENDING', 'ACCEPTED', 'REJECTED', 'EXPIRED', 'REVOKED'))
);

CREATE INDEX ix_project_invitations_project_status
    ON project_invitations (project_id, status_code, created_at DESC);

CREATE INDEX ix_project_invitations_account_pending
    ON project_invitations (account_id, status_code)
    WHERE status_code = 'PENDING';

CREATE TRIGGER trg_project_invitations_updated_at
BEFORE UPDATE ON project_invitations
FOR EACH ROW EXECUTE FUNCTION set_updated_at();