ALTER TABLE daily_project_report_runs
    ADD COLUMN approval_status varchar(30) NOT NULL DEFAULT 'PENDING_APPROVAL',
    ADD COLUMN approved_by uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    ADD COLUMN approved_at timestamptz,
    ADD COLUMN rejected_by uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    ADD COLUMN rejected_at timestamptz,
    ADD COLUMN rejection_reason varchar(500),
    ADD COLUMN snapshot_checksum varchar(128),
    ADD COLUMN next_retry_at timestamptz,
    ADD COLUMN last_error_code varchar(80);

UPDATE daily_project_report_runs
SET approval_status = 'APPROVED'
WHERE status IN ('SENT', 'FAILED');

ALTER TABLE daily_project_report_runs
    DROP CONSTRAINT ck_daily_project_report_runs_status;

ALTER TABLE daily_project_report_runs
    ADD CONSTRAINT ck_daily_project_report_runs_status
        CHECK (status IN ('CLAIMED', 'SENT', 'FAILED'));

ALTER TABLE daily_project_report_runs
    ADD CONSTRAINT ck_daily_project_report_runs_approval_status
        CHECK (approval_status IN ('PENDING_APPROVAL', 'APPROVED', 'REJECTED', 'SENDING'));

CREATE INDEX ix_daily_project_report_runs_retry
    ON daily_project_report_runs (next_retry_at)
    WHERE status = 'FAILED' AND next_retry_at IS NOT NULL;

CREATE OR REPLACE FUNCTION reject_report_snapshot_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.payload IS DISTINCT FROM NEW.payload
       OR OLD.snapshot_checksum IS DISTINCT FROM NEW.snapshot_checksum THEN
        RAISE EXCEPTION 'approved report snapshot is immutable';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_daily_report_snapshot_immutable
    BEFORE UPDATE ON daily_project_report_runs
    FOR EACH ROW EXECUTE FUNCTION reject_report_snapshot_mutation();
