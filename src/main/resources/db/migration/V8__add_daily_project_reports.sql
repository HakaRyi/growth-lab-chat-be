CREATE TABLE project_report_schedules (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id          uuid NOT NULL UNIQUE REFERENCES projects(id) ON DELETE RESTRICT,
    enabled             boolean NOT NULL DEFAULT true,
    send_time           time NOT NULL DEFAULT '08:00:00',
    timezone            varchar(64) NOT NULL DEFAULT 'Asia/Ho_Chi_Minh',
    next_run_at         timestamptz NOT NULL,
    last_run_at         timestamptz,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    version              bigint NOT NULL DEFAULT 0,

    CONSTRAINT ck_project_report_schedules_timezone_not_blank CHECK (btrim(timezone) <> '')
);

CREATE INDEX ix_project_report_schedules_due
    ON project_report_schedules (next_run_at)
    WHERE enabled = true;

CREATE TABLE task_time_logs (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id          uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    issue_id            uuid NOT NULL,
    account_id          uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    work_date           date NOT NULL,
    duration_minutes    integer NOT NULL,
    adjustment_of       uuid REFERENCES task_time_logs(id) ON DELETE RESTRICT,
    note                varchar(1000),
    created_at          timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_task_time_logs_issue
        FOREIGN KEY (project_id, issue_id) REFERENCES issues(project_id, id) ON DELETE RESTRICT,
    CONSTRAINT ck_task_time_logs_duration_nonzero CHECK (duration_minutes <> 0),
    CONSTRAINT ck_task_time_logs_note_not_blank CHECK (note IS NULL OR btrim(note) <> '')
);

CREATE INDEX ix_task_time_logs_report
    ON task_time_logs (project_id, work_date, account_id, issue_id);

CREATE TABLE daily_project_report_runs (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id          uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    report_date         date NOT NULL,
    period_start        timestamptz NOT NULL,
    period_end          timestamptz NOT NULL,
    status              varchar(20) NOT NULL DEFAULT 'CLAIMED',
    payload             jsonb,
    sent_at             timestamptz,
    retry_count         integer NOT NULL DEFAULT 0,
    last_error          text,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT uq_daily_project_report_runs_project_date UNIQUE (project_id, report_date),
    CONSTRAINT ck_daily_project_report_runs_status
        CHECK (status IN ('CLAIMED', 'SENT', 'FAILED')),
    CONSTRAINT ck_daily_project_report_runs_period CHECK (period_end > period_start)
);

CREATE INDEX ix_daily_project_report_runs_project_created
    ON daily_project_report_runs (project_id, created_at DESC);

CREATE TRIGGER trg_project_report_schedules_updated_at
    BEFORE UPDATE ON project_report_schedules
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TRIGGER trg_daily_project_report_runs_updated_at
    BEFORE UPDATE ON daily_project_report_runs
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE OR REPLACE FUNCTION reject_task_time_log_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'task_time_logs is append-only; create an adjustment record';
END;
$$;

CREATE TRIGGER trg_task_time_logs_no_update
    BEFORE UPDATE ON task_time_logs
    FOR EACH ROW EXECUTE FUNCTION reject_task_time_log_mutation();

CREATE TRIGGER trg_task_time_logs_no_delete
    BEFORE DELETE ON task_time_logs
    FOR EACH ROW EXECUTE FUNCTION reject_task_time_log_mutation();
