CREATE TABLE jobs (
    job_id BIGINT PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    description TEXT NOT NULL,
    location VARCHAR(120),
    remote BOOLEAN NOT NULL DEFAULT FALSE,
    requirements JSONB NOT NULL,
    weights JSONB NOT NULL,
    top_n SMALLINT NOT NULL DEFAULT 10,
    blind_review BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(10) NOT NULL DEFAULT 'OPEN',
    version INTEGER NOT NULL DEFAULT 1,
    change_seq BIGINT NOT NULL DEFAULT 0,
    closes_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_jobs_title_not_blank CHECK (btrim(title) <> ''),
    CONSTRAINT ck_jobs_description_not_blank CHECK (btrim(description) <> ''),
    CONSTRAINT ck_jobs_requirements_object CHECK (jsonb_typeof(requirements) = 'object'),
    CONSTRAINT ck_jobs_weights_object CHECK (jsonb_typeof(weights) = 'object'),
    CONSTRAINT ck_jobs_top_n CHECK (top_n BETWEEN 1 AND 100),
    CONSTRAINT ck_jobs_status CHECK (status IN ('OPEN', 'CLOSED')),
    CONSTRAINT ck_jobs_version CHECK (version >= 1),
    CONSTRAINT ck_jobs_change_seq CHECK (change_seq >= 0)
);

CREATE TABLE applications (
    application_id VARCHAR(64) PRIMARY KEY,
    job_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    email VARCHAR(254) NOT NULL,
    phone VARCHAR(40),
    location VARCHAR(120),
    cv_text TEXT NOT NULL,
    cv_sha256 CHAR(64) NOT NULL,
    skills TEXT[] NOT NULL DEFAULT ARRAY[]::TEXT[],
    years_experience NUMERIC(4,1) NOT NULL DEFAULT 0,
    education VARCHAR(12) NOT NULL DEFAULT 'NONE',
    processing_status VARCHAR(8) NOT NULL DEFAULT 'QUEUED',
    score NUMERIC(5,2),
    breakdown JSONB,
    matched_skills TEXT[],
    missing_skills TEXT[],
    knocked_out BOOLEAN NOT NULL DEFAULT FALSE,
    decision VARCHAR(12) NOT NULL DEFAULT 'NEW',
    decision_note TEXT,
    job_version INTEGER NOT NULL,
    scored_version INTEGER,
    applied_at TIMESTAMPTZ NOT NULL,
    scored_at TIMESTAMPTZ,
    CONSTRAINT fk_applications_job
        FOREIGN KEY (job_id) REFERENCES jobs(job_id) ON DELETE CASCADE,
    CONSTRAINT ck_applications_id_not_blank CHECK (btrim(application_id) <> ''),
    CONSTRAINT ck_applications_name_not_blank CHECK (btrim(name) <> ''),
    CONSTRAINT ck_applications_email_lowercase CHECK (email = lower(email)),
    CONSTRAINT ck_applications_cv_not_blank CHECK (cv_text <> ''),
    CONSTRAINT ck_applications_cv_sha256 CHECK (cv_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_applications_experience CHECK (years_experience BETWEEN 0 AND 60),
    CONSTRAINT ck_applications_education CHECK (
        education IN ('NONE', 'HIGH_SCHOOL', 'BACHELOR', 'MASTER', 'PHD')
    ),
    CONSTRAINT ck_applications_processing_status CHECK (
        processing_status IN ('QUEUED', 'SCORED', 'FAILED')
    ),
    CONSTRAINT ck_applications_score CHECK (score BETWEEN 0 AND 100),
    CONSTRAINT ck_applications_breakdown_object CHECK (
        breakdown IS NULL OR jsonb_typeof(breakdown) = 'object'
    ),
    CONSTRAINT ck_applications_decision CHECK (
        decision IN ('NEW', 'SHORTLISTED', 'REJECTED', 'HIRED')
    ),
    CONSTRAINT ck_applications_job_version CHECK (job_version >= 1),
    CONSTRAINT ck_applications_scored_version CHECK (
        scored_version IS NULL OR scored_version >= 1
    ),
    CONSTRAINT ck_applications_score_state CHECK (
        (processing_status = 'SCORED' AND score IS NOT NULL AND scored_version IS NOT NULL AND scored_at IS NOT NULL)
        OR
        (processing_status IN ('QUEUED', 'FAILED') AND score IS NULL AND scored_version IS NULL AND scored_at IS NULL)
    )
);

CREATE TABLE job_changes (
    job_id BIGINT NOT NULL,
    seq BIGINT NOT NULL,
    type VARCHAR(24) NOT NULL,
    payload JSONB NOT NULL,
    ts TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (job_id, seq),
    CONSTRAINT fk_job_changes_job
        FOREIGN KEY (job_id) REFERENCES jobs(job_id) ON DELETE CASCADE,
    CONSTRAINT ck_job_changes_seq CHECK (seq >= 1),
    CONSTRAINT ck_job_changes_type CHECK (
        type IN ('TOP_CHANGED', 'DECISION_CHANGED', 'JOB_UPDATED', 'RESCORE_COMPLETED', 'JOB_CLOSED')
    ),
    CONSTRAINT ck_job_changes_payload_object CHECK (jsonb_typeof(payload) = 'object')
);

