-- Existing and unclassified comments remain internal. Attachments inherit their
-- parent comment's classification; there is no independent public object URL.
ALTER TABLE comments ADD COLUMN customer_visible boolean NOT NULL DEFAULT false;
CREATE INDEX ix_comments_customer_visible_issue_created
    ON comments(project_id, issue_id, created_at, id)
    WHERE customer_visible = true AND deleted_at IS NULL;
