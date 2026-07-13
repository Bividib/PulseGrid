SELECT a.id AS attempt_id
FROM job_attempts a
JOIN jobs j ON j.id = a.job_id
WHERE a.status IN ('ASSIGNED', 'STARTING', 'RUNNING')
  AND a.lease_expires_at IS NOT NULL
  AND a.lease_expires_at < :now
  AND j.current_attempt_id = a.id
  AND j.status IN ('SCHEDULED', 'STARTING', 'RUNNING', 'CANCEL_REQUESTED')
ORDER BY a.lease_expires_at, a.id
LIMIT :limit
