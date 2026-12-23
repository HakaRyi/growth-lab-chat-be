ALTER TABLE issues
    ADD COLUMN report_source varchar(20) NOT NULL DEFAULT 'TEAM_DEV',
    ADD COLUMN closed_at timestamptz,
    ADD COLUMN closed_by uuid REFERENCES accounts(id) ON DELETE RESTRICT;

ALTER TABLE issues
    ADD CONSTRAINT ck_issues_report_source
        CHECK (report_source IN ('CUSTOMER', 'TEAM_DEV'));

UPDATE issues
SET report_source = 'CUSTOMER'
WHERE id IN (
    SELECT issue_id
    FROM bug_requests
    WHERE issue_id IS NOT NULL
);

ALTER TABLE issues DROP CONSTRAINT ck_issues_core_status;

ALTER TABLE issues
    ADD CONSTRAINT ck_issues_core_status
        CHECK (status_code IN ('TODO', 'IN_PROGRESS', 'REVIEW', 'TESTING', 'DONE', 'CLOSED'));
