CREATE TABLE issue_review_rounds (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id   uuid NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    issue_id     uuid NOT NULL,
    round_number int NOT NULL,
    status_code  varchar(20) NOT NULL DEFAULT 'PENDING',
    submitted_by uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    submitted_at timestamptz NOT NULL DEFAULT now(),
    completed_at timestamptz,
    version      bigint NOT NULL DEFAULT 0,

    CONSTRAINT ck_review_round_number CHECK (round_number > 0),
    CONSTRAINT ck_review_round_status CHECK (status_code IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT uq_issue_review_round UNIQUE (issue_id, round_number),
    CONSTRAINT fk_review_round_issue FOREIGN KEY (project_id, issue_id)
        REFERENCES issues(project_id, id) ON DELETE RESTRICT
);

CREATE UNIQUE INDEX uq_issue_review_one_pending
    ON issue_review_rounds(issue_id)
    WHERE status_code = 'PENDING';

CREATE TABLE issue_review_decisions (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    round_id            uuid NOT NULL REFERENCES issue_review_rounds(id) ON DELETE RESTRICT,
    reviewer_type       varchar(20) NOT NULL,
    reviewer_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    decision_code       varchar(20) NOT NULL,
    reason              varchar(2000),
    decided_at          timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT ck_review_reviewer_type CHECK (reviewer_type IN ('PO', 'CUSTOMER')),
    CONSTRAINT ck_review_decision_code CHECK (decision_code IN ('APPROVED', 'REJECTED')),
    CONSTRAINT uq_review_decision_per_type UNIQUE (round_id, reviewer_type),
    CONSTRAINT ck_review_reject_reason CHECK (decision_code <> 'REJECTED' OR btrim(coalesce(reason, '')) <> '')
);
