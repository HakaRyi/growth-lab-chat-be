-- Dọn dữ liệu cũ trước khi thu hẹp role
UPDATE project_invitations SET role_code = 'MEMBER' WHERE role_code = 'ADMIN';

ALTER TABLE project_invitations ALTER COLUMN account_id DROP NOT NULL;

ALTER TABLE project_invitations DROP CONSTRAINT ck_project_invitations_role;
ALTER TABLE project_invitations ADD CONSTRAINT ck_project_invitations_role
    CHECK (role_code IN ('OWNER', 'MEMBER'));

ALTER TABLE project_invitations ADD CONSTRAINT ck_project_invitations_email_not_blank
    CHECK (btrim(email) <> '');

-- Lời mời đã accept phải gắn với một account
ALTER TABLE project_invitations ADD CONSTRAINT ck_project_invitations_accepted_has_account
    CHECK (status_code <> 'ACCEPTED' OR account_id IS NOT NULL);

-- Chống trùng PENDING theo email (chống race condition)
CREATE UNIQUE INDEX uq_project_invitations_pending_email
    ON project_invitations (project_id, lower(btrim(email)))
    WHERE status_code = 'PENDING';

CREATE INDEX ix_project_invitations_email
    ON project_invitations (lower(btrim(email)));