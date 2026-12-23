ALTER TABLE comments
    DROP CONSTRAINT ck_comments_body,
    ADD CONSTRAINT ck_comments_body
        CHECK (body = '' OR char_length(btrim(body)) BETWEEN 1 AND 10000);

ALTER TABLE attachments
    ADD COLUMN storage_deleted_at timestamptz;

CREATE OR REPLACE FUNCTION require_attachment_for_empty_comment()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.body = ''
        AND NEW.deleted_at IS NULL
        AND NOT EXISTS (
            SELECT 1 FROM attachments
            WHERE comment_id = NEW.id
              AND project_id = NEW.project_id
              AND archived_at IS NULL
        ) THEN
        RAISE EXCEPTION 'a comment without text must have an active attachment';
    END IF;
    RETURN NEW;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_empty_comment_requires_attachment
AFTER INSERT OR UPDATE ON comments
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW
EXECUTE FUNCTION require_attachment_for_empty_comment();
