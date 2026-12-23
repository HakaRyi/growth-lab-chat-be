CREATE TABLE project_report_recipients (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    email varchar(320) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_project_report_recipient UNIQUE (project_id, email),
    CONSTRAINT ck_project_report_recipient_email CHECK (btrim(email) <> '')
);

CREATE INDEX ix_project_report_recipients_project
    ON project_report_recipients (project_id);

CREATE TRIGGER trg_project_report_recipients_updated_at
    BEFORE UPDATE ON project_report_recipients
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
