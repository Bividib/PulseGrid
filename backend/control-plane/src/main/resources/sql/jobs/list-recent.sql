SELECT j.id, s.name, s.image, s.command, j.status, j.queued_at, j.started_at, j.finished_at
FROM jobs j
JOIN job_submissions s ON s.id = j.submission_id
ORDER BY j.created_at DESC
LIMIT 100
