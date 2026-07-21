ALTER TABLE notifications
    ADD COLUMN deleted_at timestamptz;

CREATE INDEX notifications_user_visible_idx
    ON notifications(user_id, created_at DESC)
    WHERE deleted_at IS NULL;
