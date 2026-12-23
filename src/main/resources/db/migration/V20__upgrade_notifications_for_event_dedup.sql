-- Upgrade the notifications table created in V1 for event-level deduplication.
-- V1 is an immutable baseline migration; evolve its schema here instead of recreating it.

ALTER TABLE notifications RENAME COLUMN entity_type TO target_type;
ALTER TABLE notifications RENAME COLUMN entity_id TO target_id;
ALTER TABLE notifications RENAME COLUMN payload TO details;
ALTER TABLE notifications
    RENAME CONSTRAINT ck_notifications_entity_type_not_blank TO ck_notifications_target_type_not_blank;

ALTER TABLE notifications
    ADD COLUMN event_id uuid,
    ADD COLUMN summary varchar(500);

-- Existing notifications need distinct event keys before the uniqueness constraint is added.
UPDATE notifications
SET event_id = gen_random_uuid()
WHERE event_id IS NULL;

UPDATE notifications
SET summary = 'Notification'
WHERE summary IS NULL;

ALTER TABLE notifications
    ALTER COLUMN event_id SET NOT NULL,
    ALTER COLUMN summary SET NOT NULL;

ALTER TABLE notifications
    ADD CONSTRAINT uq_notifications_event_recipient UNIQUE (event_id, recipient_account_id),
    ADD CONSTRAINT ck_notifications_summary_not_blank CHECK (btrim(summary) <> '');

-- Keep ck_notifications_not_self: GO-31 suppresses actor-generated notifications.
-- Automated reminders use a null actor_account_id, so the check does not suppress them.

DROP INDEX IF EXISTS ix_notifications_recipient_unread;
DROP INDEX IF EXISTS ix_notifications_recipient_all;

CREATE INDEX ix_notifications_recipient_created
    ON notifications (recipient_account_id, created_at DESC, id DESC);
CREATE INDEX ix_notifications_unread_recipient
    ON notifications (recipient_account_id, created_at DESC)
    WHERE read_at IS NULL;
