-- Customer intake is distinct from issues. Active VIEWERs request; only the active
-- OWNER reviews. Keep the original reporter and immutable review evidence.
CREATE TABLE bug_requests (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    requester_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    title varchar(300) NOT NULL,
    description text,
    priority_code varchar(20) NOT NULL DEFAULT 'MEDIUM',
    status_code varchar(20) NOT NULL DEFAULT 'PENDING_APPROVAL',
    reviewer_account_id uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    reviewed_at timestamptz,
    rejection_reason varchar(2000),
    issue_id uuid UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 0,
    CONSTRAINT fk_bug_requests_project_issue FOREIGN KEY (project_id, issue_id)
        REFERENCES issues(project_id, id) ON DELETE RESTRICT,
    CONSTRAINT ck_bug_requests_title CHECK (btrim(title) <> ''),
    CONSTRAINT ck_bug_requests_description CHECK (description IS NULL OR length(description) <= 20000),
    CONSTRAINT ck_bug_requests_priority CHECK (priority_code IN ('LOW', 'MEDIUM', 'HIGH', 'HIGHEST')),
    CONSTRAINT ck_bug_requests_review_state CHECK (
        (status_code = 'PENDING_APPROVAL' AND reviewer_account_id IS NULL AND reviewed_at IS NULL
            AND rejection_reason IS NULL AND issue_id IS NULL)
        OR (status_code = 'APPROVED' AND reviewer_account_id IS NOT NULL AND reviewed_at IS NOT NULL
            AND rejection_reason IS NULL AND issue_id IS NOT NULL)
        OR (status_code = 'REJECTED' AND reviewer_account_id IS NOT NULL AND reviewed_at IS NOT NULL
            AND rejection_reason IS NOT NULL AND btrim(rejection_reason) <> '' AND issue_id IS NULL)
    )
);

CREATE INDEX ix_bug_requests_project_created ON bug_requests(project_id, created_at DESC, id DESC);
CREATE INDEX ix_bug_requests_requester ON bug_requests(project_id, requester_account_id, created_at DESC, id DESC);
CREATE INDEX ix_bug_requests_pending ON bug_requests(project_id, created_at DESC) WHERE status_code = 'PENDING_APPROVAL';
CREATE TRIGGER tr_bug_requests_updated_at BEFORE UPDATE ON bug_requests
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
