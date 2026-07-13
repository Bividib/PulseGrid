ALTER TABLE job_submissions ADD COLUMN deadline_at TIMESTAMPTZ NULL;
CREATE INDEX job_submissions_deadline_idx ON job_submissions(deadline_at) WHERE deadline_at IS NOT NULL;
