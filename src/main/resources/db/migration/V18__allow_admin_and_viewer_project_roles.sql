ALTER TABLE project_memberships
    DROP CONSTRAINT ck_project_memberships_role;

ALTER TABLE project_memberships
    ADD CONSTRAINT ck_project_memberships_role
        CHECK (role_code IN ('OWNER', 'ADMIN', 'MEMBER', 'VIEWER'));