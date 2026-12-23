ALTER TABLE comments
    ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN deleted_at timestamptz,
    ADD COLUMN deleted_by uuid REFERENCES accounts(id) ON DELETE RESTRICT,
    ADD CONSTRAINT ck_comments_deletion_actor
        CHECK ((deleted_at IS NULL AND deleted_by IS NULL)
            OR (deleted_at IS NOT NULL AND deleted_by IS NOT NULL));

DROP TRIGGER trg_comments_immutable ON comments;

CREATE OR REPLACE FUNCTION guard_comment_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'comments cannot be hard deleted';
    END IF;

    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.issue_id IS DISTINCT FROM OLD.issue_id
        OR NEW.author_account_id IS DISTINCT FROM OLD.author_account_id
        OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'comment identity fields are immutable';
    END IF;

    IF OLD.deleted_at IS NOT NULL THEN
        RAISE EXCEPTION 'deleted comments cannot be changed';
    END IF;

    IF NEW.deleted_at IS NOT NULL AND NEW.body IS DISTINCT FROM OLD.body THEN
        RAISE EXCEPTION 'comment body cannot be edited while soft-deleting it';
    END IF;

    IF NEW.deleted_at IS NULL AND NEW.deleted_by IS DISTINCT FROM OLD.deleted_by THEN
        RAISE EXCEPTION 'comment deletion actor requires a deletion timestamp';
    END IF;

    IF NEW.body IS NOT DISTINCT FROM OLD.body
        AND NEW.deleted_at IS NOT DISTINCT FROM OLD.deleted_at
        AND NEW.deleted_by IS NOT DISTINCT FROM OLD.deleted_by THEN
        RAISE EXCEPTION 'comment update must change its body or soft-delete it';
    END IF;

    NEW.updated_at = now();
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_comments_guard_mutation
BEFORE UPDATE OR DELETE ON comments
FOR EACH ROW EXECUTE FUNCTION guard_comment_mutation();
