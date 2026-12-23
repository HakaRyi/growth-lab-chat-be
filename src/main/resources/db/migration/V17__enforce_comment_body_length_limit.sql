ALTER TABLE comments
    DROP CONSTRAINT IF EXISTS ck_comments_body;

ALTER TABLE comments
    ADD CONSTRAINT ck_comments_body
    CHECK (body = '' OR char_length(btrim(body)) BETWEEN 1 AND 5000) NOT VALID;