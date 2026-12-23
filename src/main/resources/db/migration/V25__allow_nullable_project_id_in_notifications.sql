-- Allow notifications without a project context (e.g., 1:1 DM, Global Group, Global Channel).
ALTER TABLE notifications
    ALTER COLUMN project_id DROP NOT NULL;
