ALTER TABLE notifications DROP CONSTRAINT notifications_category_check;
UPDATE notifications SET category = 'ADMINISTRATION' WHERE category = 'OPERATOR';
ALTER TABLE notifications ADD CONSTRAINT notifications_category_check
    CHECK (category IN ('SUCCEEDED','FAILED','RETRYING','CANCELLED','ADMINISTRATION'));
