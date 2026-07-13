UPDATE resource_allocations
SET active = FALSE,
    released_at = :releasedAt
WHERE job_attempt_id = :attemptId
  AND active = TRUE
