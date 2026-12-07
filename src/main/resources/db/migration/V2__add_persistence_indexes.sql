CREATE UNIQUE INDEX uq_applications_job_email_ci
    ON applications (job_id, lower(email));

CREATE INDEX idx_applications_rank
    ON applications (job_id, score DESC, applied_at ASC, application_id ASC)
    WHERE knocked_out = FALSE AND processing_status = 'SCORED';

CREATE INDEX idx_applications_job_decision
    ON applications (job_id, decision);

CREATE INDEX idx_applications_job_processing_status
    ON applications (job_id, processing_status);

CREATE INDEX idx_job_changes_job_ts
    ON job_changes (job_id, ts DESC);

