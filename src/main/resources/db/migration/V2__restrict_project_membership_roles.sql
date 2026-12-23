-- Project membership roles are OWNER and MEMBER only.
-- System-wide ADMIN belongs to the account/user authorization model, not a project membership.

UPDATE project_memberships
SET role_code = 'MEMBER',
    updated_at = now(),
    version = version + 1
WHERE role_code = 'ADMIN';

ALTER TABLE project_memberships
    DROP CONSTRAINT ck_project_memberships_role;

ALTER TABLE project_memberships
    ADD CONSTRAINT ck_project_memberships_role
        CHECK (role_code IN ('OWNER', 'MEMBER'));
