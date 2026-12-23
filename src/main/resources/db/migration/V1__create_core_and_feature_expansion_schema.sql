-- Project Go - PostgreSQL schema
-- Scope: Core Development + Feature Expansion.
-- Advanced Features are intentionally not materialized yet; see the notes at the end.
-- Authentication and authorization are handled by the Spring Boot backend, not Supabase Auth/RLS.

CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- -----------------------------------------------------------------------------
-- Shared trigger functions
-- -----------------------------------------------------------------------------

CREATE OR REPLACE FUNCTION set_updated_at()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION reject_activity_history_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'activity_histories is append-only';
END;
$$;

CREATE OR REPLACE FUNCTION reject_comment_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'comments is immutable';
END;
$$;

-- -----------------------------------------------------------------------------
-- Identity and session
-- -----------------------------------------------------------------------------

CREATE TABLE accounts (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    email               varchar(320) NOT NULL,
    password_hash       varchar(255) NOT NULL,
    display_name        varchar(120) NOT NULL,
    avatar_url          text,
    is_enabled          boolean NOT NULL DEFAULT true,
    disabled_at         timestamptz,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT ck_accounts_email_not_blank
        CHECK (btrim(email) <> ''),
    CONSTRAINT ck_accounts_display_name_not_blank
        CHECK (btrim(display_name) <> ''),
    CONSTRAINT ck_accounts_disabled_state
        CHECK ((is_enabled AND disabled_at IS NULL) OR (NOT is_enabled AND disabled_at IS NOT NULL))
);

CREATE UNIQUE INDEX uq_accounts_email_normalized
    ON accounts (lower(btrim(email)));

CREATE TABLE refresh_sessions (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id          uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    token_hash          varchar(128) NOT NULL,
    issued_at           timestamptz NOT NULL DEFAULT now(),
    expires_at          timestamptz NOT NULL,
    revoked_at          timestamptz,

    CONSTRAINT uq_refresh_sessions_token_hash UNIQUE (token_hash),
    CONSTRAINT ck_refresh_sessions_expiry CHECK (expires_at > issued_at)
);

CREATE INDEX ix_refresh_sessions_account_active
    ON refresh_sessions (account_id, expires_at)
    WHERE revoked_at IS NULL;

-- -----------------------------------------------------------------------------
-- Project and membership
-- -----------------------------------------------------------------------------

CREATE TABLE projects (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_key         varchar(10) NOT NULL,
    name                varchar(160) NOT NULL,
    description         text,
    creator_account_id  uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    next_issue_number   bigint NOT NULL DEFAULT 1,
    archived_at         timestamptz,
    archived_by         uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    version             bigint NOT NULL DEFAULT 0,

    CONSTRAINT uq_projects_project_key UNIQUE (project_key),
    CONSTRAINT ck_projects_key_format CHECK (project_key ~ '^[A-Z][A-Z0-9]{1,9}$'),
    CONSTRAINT ck_projects_name_not_blank CHECK (btrim(name) <> ''),
    CONSTRAINT ck_projects_next_issue_number CHECK (next_issue_number > 0),
    CONSTRAINT ck_projects_archive_actor
        CHECK ((archived_at IS NULL AND archived_by IS NULL)
            OR (archived_at IS NOT NULL AND archived_by IS NOT NULL))
);

CREATE TABLE project_memberships (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id          uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    account_id          uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    role_code           varchar(20) NOT NULL,
    membership_status   varchar(20) NOT NULL DEFAULT 'ACTIVE',
    invited_by          uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    joined_at           timestamptz NOT NULL DEFAULT now(),
    removed_at          timestamptz,
    removed_by          uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    version             bigint NOT NULL DEFAULT 0,

    CONSTRAINT uq_project_memberships_project_account UNIQUE (project_id, account_id),
    CONSTRAINT ck_project_memberships_role
        CHECK (role_code IN ('OWNER', 'ADMIN', 'MEMBER')),
    CONSTRAINT ck_project_memberships_status
        CHECK (membership_status IN ('ACTIVE', 'REMOVED')),
    CONSTRAINT ck_project_memberships_removed_state
        CHECK ((membership_status = 'ACTIVE' AND removed_at IS NULL AND removed_by IS NULL)
            OR (membership_status = 'REMOVED' AND removed_at IS NOT NULL))
);

-- Exactly one active OWNER is enforced once the owner membership is created.
-- Project creation and ownership transfer must update project + memberships atomically.
CREATE UNIQUE INDEX uq_project_memberships_one_active_owner
    ON project_memberships (project_id)
    WHERE role_code = 'OWNER' AND membership_status = 'ACTIVE';

CREATE INDEX ix_project_memberships_account_active
    ON project_memberships (account_id, project_id)
    WHERE membership_status = 'ACTIVE';

-- -----------------------------------------------------------------------------
-- Epic, Sprint and Issue
-- -----------------------------------------------------------------------------

CREATE TABLE epics (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id          uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    title               varchar(240) NOT NULL,
    description         text,
    created_by          uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    archived_at         timestamptz,
    archived_by         uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    version             bigint NOT NULL DEFAULT 0,

    CONSTRAINT uq_epics_project_id_id UNIQUE (project_id, id),
    CONSTRAINT ck_epics_title_not_blank CHECK (btrim(title) <> ''),
    CONSTRAINT ck_epics_archive_actor
        CHECK ((archived_at IS NULL AND archived_by IS NULL)
            OR (archived_at IS NOT NULL AND archived_by IS NOT NULL))
);

CREATE INDEX ix_epics_project_active
    ON epics (project_id, created_at DESC)
    WHERE archived_at IS NULL;

CREATE TABLE sprints (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id          uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    name                varchar(160) NOT NULL,
    goal                text,
    status_code         varchar(20) NOT NULL DEFAULT 'PLANNED',
    planned_start_at    timestamptz,
    planned_end_at      timestamptz,
    started_at          timestamptz,
    completed_at        timestamptz,
    created_by          uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    archived_at         timestamptz,
    archived_by         uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    version             bigint NOT NULL DEFAULT 0,

    CONSTRAINT uq_sprints_project_id_id UNIQUE (project_id, id),
    CONSTRAINT ck_sprints_name_not_blank CHECK (btrim(name) <> ''),
    CONSTRAINT ck_sprints_status
        CHECK (status_code IN ('PLANNED', 'ACTIVE', 'COMPLETED')),
    CONSTRAINT ck_sprints_planned_dates
        CHECK (planned_start_at IS NULL OR planned_end_at IS NULL OR planned_end_at > planned_start_at),
    CONSTRAINT ck_sprints_actual_state
        CHECK ((status_code = 'PLANNED' AND started_at IS NULL AND completed_at IS NULL)
            OR (status_code = 'ACTIVE' AND started_at IS NOT NULL AND completed_at IS NULL)
            OR (status_code = 'COMPLETED' AND started_at IS NOT NULL AND completed_at IS NOT NULL)),
    CONSTRAINT ck_sprints_completion_time
        CHECK (completed_at IS NULL OR completed_at >= started_at),
    CONSTRAINT ck_sprints_archive_state
        CHECK (archived_at IS NULL OR status_code = 'PLANNED'),
    CONSTRAINT ck_sprints_archive_actor
        CHECK ((archived_at IS NULL AND archived_by IS NULL)
            OR (archived_at IS NOT NULL AND archived_by IS NOT NULL))
);

CREATE UNIQUE INDEX uq_sprints_one_active_per_project
    ON sprints (project_id)
    WHERE status_code = 'ACTIVE' AND archived_at IS NULL;

CREATE INDEX ix_sprints_project_status
    ON sprints (project_id, status_code, created_at DESC)
    WHERE archived_at IS NULL;

CREATE TABLE issues (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id          uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    issue_number        bigint NOT NULL,
    issue_key           varchar(32) NOT NULL,
    title               varchar(300) NOT NULL,
    description         text,
    issue_type          varchar(20) NOT NULL,
    priority_code       varchar(20) NOT NULL DEFAULT 'MEDIUM',
    status_code         varchar(40) NOT NULL DEFAULT 'TODO',
    reporter_account_id uuid NOT NULL,
    assignee_account_id uuid,
    epic_id             uuid,
    sprint_id           uuid,
    parent_issue_id     uuid,
    story_points        smallint,
    due_at              timestamptz,
    archived_at         timestamptz,
    archived_by         uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    version             bigint NOT NULL DEFAULT 0,

    CONSTRAINT uq_issues_project_number UNIQUE (project_id, issue_number),
    CONSTRAINT uq_issues_issue_key UNIQUE (issue_key),
    CONSTRAINT uq_issues_project_id_id UNIQUE (project_id, id),
    CONSTRAINT ck_issues_number CHECK (issue_number > 0),
    CONSTRAINT ck_issues_key_format CHECK (issue_key ~ '^[A-Z][A-Z0-9]{1,9}-[1-9][0-9]*$'),
    CONSTRAINT ck_issues_title_not_blank CHECK (btrim(title) <> ''),
    CONSTRAINT ck_issues_type CHECK (issue_type IN ('STORY', 'TASK', 'BUG')),
    CONSTRAINT ck_issues_priority CHECK (priority_code IN ('LOW', 'MEDIUM', 'HIGH', 'HIGHEST')),
    CONSTRAINT ck_issues_core_status
        CHECK (status_code IN ('TODO', 'IN_PROGRESS', 'REVIEW', 'TESTING', 'DONE')),
    CONSTRAINT ck_issues_story_points CHECK (story_points IS NULL OR story_points BETWEEN 0 AND 100),
    CONSTRAINT ck_issues_not_own_parent CHECK (parent_issue_id IS NULL OR parent_issue_id <> id),
    CONSTRAINT ck_issues_archive_actor
        CHECK ((archived_at IS NULL AND archived_by IS NULL)
            OR (archived_at IS NOT NULL AND archived_by IS NOT NULL)),
    CONSTRAINT fk_issues_reporter_membership
        FOREIGN KEY (project_id, reporter_account_id)
        REFERENCES project_memberships(project_id, account_id) ON DELETE RESTRICT,
    CONSTRAINT fk_issues_assignee_membership
        FOREIGN KEY (project_id, assignee_account_id)
        REFERENCES project_memberships(project_id, account_id) ON DELETE RESTRICT,
    CONSTRAINT fk_issues_epic_same_project
        FOREIGN KEY (project_id, epic_id)
        REFERENCES epics(project_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_issues_sprint_same_project
        FOREIGN KEY (project_id, sprint_id)
        REFERENCES sprints(project_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_issues_parent_same_project
        FOREIGN KEY (project_id, parent_issue_id)
        REFERENCES issues(project_id, id) ON DELETE RESTRICT
);

CREATE INDEX ix_issues_project_active_updated
    ON issues (project_id, updated_at DESC, id)
    WHERE archived_at IS NULL;

CREATE INDEX ix_issues_backlog
    ON issues (project_id, priority_code, created_at, id)
    WHERE sprint_id IS NULL AND archived_at IS NULL;

CREATE INDEX ix_issues_sprint_board
    ON issues (project_id, sprint_id, status_code, priority_code, id)
    WHERE archived_at IS NULL;

CREATE INDEX ix_issues_assignee
    ON issues (project_id, assignee_account_id, status_code)
    WHERE archived_at IS NULL;

CREATE INDEX ix_issues_epic
    ON issues (project_id, epic_id, status_code)
    WHERE archived_at IS NULL;

CREATE INDEX ix_issues_parent
    ON issues (project_id, parent_issue_id)
    WHERE parent_issue_id IS NOT NULL AND archived_at IS NULL;

CREATE INDEX ix_issues_title_search
    ON issues USING gin (title gin_trgm_ops);

-- -----------------------------------------------------------------------------
-- Collaboration and append-only audit
-- -----------------------------------------------------------------------------

CREATE TABLE comments (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id          uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    issue_id            uuid NOT NULL,
    author_account_id   uuid NOT NULL,
    body                text NOT NULL,
    created_at          timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT uq_comments_project_id_id UNIQUE (project_id, id),
    CONSTRAINT ck_comments_body
        CHECK (char_length(btrim(body)) BETWEEN 1 AND 10000),
    CONSTRAINT fk_comments_issue_same_project
        FOREIGN KEY (project_id, issue_id)
        REFERENCES issues(project_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_comments_author_membership
        FOREIGN KEY (project_id, author_account_id)
        REFERENCES project_memberships(project_id, account_id) ON DELETE RESTRICT
);

CREATE INDEX ix_comments_issue_created
    ON comments (project_id, issue_id, created_at, id);

CREATE TRIGGER trg_comments_immutable
BEFORE UPDATE OR DELETE ON comments
FOR EACH ROW EXECUTE FUNCTION reject_comment_mutation();

CREATE TABLE activity_histories (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id          uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    actor_account_id    uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    action_code         varchar(80) NOT NULL,
    object_type         varchar(50) NOT NULL,
    object_id           uuid NOT NULL,
    before_data         jsonb,
    after_data          jsonb,
    occurred_at         timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT ck_activity_histories_action_not_blank CHECK (btrim(action_code) <> ''),
    CONSTRAINT ck_activity_histories_object_type_not_blank CHECK (btrim(object_type) <> ''),
    CONSTRAINT ck_activity_histories_has_change
        CHECK (before_data IS NOT NULL OR after_data IS NOT NULL)
);

CREATE INDEX ix_activity_histories_project_time
    ON activity_histories (project_id, occurred_at DESC, id DESC);

CREATE INDEX ix_activity_histories_object_time
    ON activity_histories (project_id, object_type, object_id, occurred_at DESC, id DESC);

CREATE INDEX ix_activity_histories_actor_time
    ON activity_histories (actor_account_id, occurred_at DESC)
    WHERE actor_account_id IS NOT NULL;

CREATE TRIGGER trg_activity_histories_append_only
BEFORE UPDATE OR DELETE ON activity_histories
FOR EACH ROW EXECUTE FUNCTION reject_activity_history_mutation();

-- -----------------------------------------------------------------------------
-- Feature Expansion: attachments and notifications
-- -----------------------------------------------------------------------------

CREATE TABLE attachments (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id          uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    issue_id            uuid,
    comment_id          uuid,
    uploader_account_id uuid NOT NULL,
    object_path         text NOT NULL,
    original_filename   varchar(512) NOT NULL,
    content_type        varchar(255) NOT NULL,
    size_bytes          bigint NOT NULL,
    archived_at         timestamptz,
    archived_by         uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    created_at          timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT uq_attachments_object_path UNIQUE (object_path),
    CONSTRAINT ck_attachments_filename_not_blank CHECK (btrim(original_filename) <> ''),
    CONSTRAINT ck_attachments_object_path_not_blank CHECK (btrim(object_path) <> ''),
    CONSTRAINT ck_attachments_size CHECK (size_bytes > 0),
    CONSTRAINT ck_attachments_exactly_one_target
        CHECK ((issue_id IS NOT NULL AND comment_id IS NULL)
            OR (issue_id IS NULL AND comment_id IS NOT NULL)),
    CONSTRAINT ck_attachments_archive_actor
        CHECK ((archived_at IS NULL AND archived_by IS NULL)
            OR (archived_at IS NOT NULL AND archived_by IS NOT NULL)),
    CONSTRAINT fk_attachments_issue_same_project
        FOREIGN KEY (project_id, issue_id)
        REFERENCES issues(project_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_attachments_comment_same_project
        FOREIGN KEY (project_id, comment_id)
        REFERENCES comments(project_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_attachments_uploader_membership
        FOREIGN KEY (project_id, uploader_account_id)
        REFERENCES project_memberships(project_id, account_id) ON DELETE RESTRICT
);

CREATE INDEX ix_attachments_issue
    ON attachments (project_id, issue_id, created_at, id)
    WHERE issue_id IS NOT NULL AND archived_at IS NULL;

CREATE INDEX ix_attachments_comment
    ON attachments (project_id, comment_id, created_at, id)
    WHERE comment_id IS NOT NULL AND archived_at IS NULL;

CREATE TABLE notifications (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    recipient_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    actor_account_id    uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    project_id          uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    event_type          varchar(80) NOT NULL,
    entity_type         varchar(50) NOT NULL,
    entity_id           uuid NOT NULL,
    payload             jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at          timestamptz NOT NULL DEFAULT now(),
    read_at             timestamptz,

    CONSTRAINT ck_notifications_event_type_not_blank CHECK (btrim(event_type) <> ''),
    CONSTRAINT ck_notifications_entity_type_not_blank CHECK (btrim(entity_type) <> ''),
    CONSTRAINT ck_notifications_not_self
        CHECK (actor_account_id IS NULL OR actor_account_id <> recipient_account_id)
);

CREATE INDEX ix_notifications_recipient_unread
    ON notifications (recipient_account_id, created_at DESC, id DESC)
    WHERE read_at IS NULL;

CREATE INDEX ix_notifications_recipient_all
    ON notifications (recipient_account_id, created_at DESC, id DESC);

-- -----------------------------------------------------------------------------
-- updated_at triggers
-- -----------------------------------------------------------------------------

CREATE TRIGGER trg_accounts_updated_at
BEFORE UPDATE ON accounts
FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TRIGGER trg_projects_updated_at
BEFORE UPDATE ON projects
FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TRIGGER trg_project_memberships_updated_at
BEFORE UPDATE ON project_memberships
FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TRIGGER trg_epics_updated_at
BEFORE UPDATE ON epics
FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TRIGGER trg_sprints_updated_at
BEFORE UPDATE ON sprints
FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TRIGGER trg_issues_updated_at
BEFORE UPDATE ON issues
FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- -----------------------------------------------------------------------------
-- Database documentation
-- -----------------------------------------------------------------------------

COMMENT ON TABLE accounts IS 'Application-managed identities. Password hashes only; no plaintext credentials.';
COMMENT ON TABLE refresh_sessions IS 'Revocable and rotatable refresh-token sessions stored in PostgreSQL.';
COMMENT ON TABLE projects IS 'Primary authorization and data-isolation boundary.';
COMMENT ON COLUMN projects.next_issue_number IS 'Atomically incremented by the application when generating project issue keys.';
COMMENT ON TABLE project_memberships IS 'One account-to-project relationship with a fixed Core role and lifecycle state.';
COMMENT ON TABLE epics IS 'Project-scoped grouping of issues; archive unlinks issues in application transaction.';
COMMENT ON TABLE sprints IS 'PLANNED/ACTIVE/COMPLETED sprint lifecycle. Partial index allows one active sprint per project.';
COMMENT ON TABLE issues IS 'Central work item. Backlog is the query sprint_id IS NULL AND archived_at IS NULL.';
COMMENT ON COLUMN issues.parent_issue_id IS 'Feature Expansion sub-task parent; application limits nesting to one level and rejects cycles.';
COMMENT ON COLUMN issues.story_points IS 'Relative estimate. NULL means not estimated; permitted scale is enforced by application policy.';
COMMENT ON TABLE comments IS 'Immutable Core comments; no update/delete API.';
COMMENT ON TABLE activity_histories IS 'Append-only audit log written in the same transaction as the business change.';
COMMENT ON TABLE attachments IS 'Supabase Storage object metadata for exactly one Issue or Comment target; binary data is not stored in PostgreSQL.';
COMMENT ON TABLE notifications IS 'In-app notifications. Authorization is rechecked when a recipient opens the target entity.';

-- -----------------------------------------------------------------------------
-- Advanced Features: planned migration path, intentionally no tables yet
-- -----------------------------------------------------------------------------
-- 1. Custom Workflow
--    Add workflow_definitions, workflow_statuses and workflow_transitions.
--    Backfill the current five status codes into a default workflow per project,
--    then replace issues.status_code with workflow_status_id in an expand/migrate/contract sequence.
--
-- 2. Custom Roles and Permissions
--    Add roles, permissions and role_permissions. Backfill OWNER/ADMIN/MEMBER as
--    system roles. Preserve the exactly-one-OWNER invariant during migration.
--
-- 3. Analytics
--    Start with queries/views over issues, sprints and activity_histories. Add a
--    materialized view or snapshot table only after measuring a real bottleneck.
--
-- 4. Redis
--    Redis is external infrastructure, not a PostgreSQL table and never the source
--    of truth. Use namespaced keys, TTL, explicit invalidation and a database fallback.
