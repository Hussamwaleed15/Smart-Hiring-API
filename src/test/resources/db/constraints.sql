\set ON_ERROR_STOP on

INSERT INTO jobs (
    job_id, title, description, requirements, weights
) VALUES (
    2001,
    'Backend Engineer',
    'Build event pipelines',
    '{"required_skills":[],"nice_to_have_skills":[],"min_years_experience":0,"min_education":"NONE"}',
    '{"skills":0.5,"experience":0.2,"education":0.1,"text_similarity":0.2}'
);

INSERT INTO applications (
    application_id, job_id, name, email, cv_text, cv_sha256,
    job_version, applied_at
) VALUES (
    'app-1', 2001, 'Sara Ali', 'sara@example.com', 'PostgreSQL engineer',
    repeat('a', 64), 1, '2026-12-08T08:00:00Z'
);

-- Valid control: a complete SCORED row must be accepted.
INSERT INTO applications (
    application_id, job_id, name, email, cv_text, cv_sha256,
    processing_status, score, breakdown, job_version, scored_version,
    applied_at, scored_at
) VALUES (
    'app-scored-control', 2001, 'Valid Scored', 'scored@example.com', 'Valid scored row',
    repeat('f', 64), 'SCORED', 85.50, '{}', 1, 1,
    '2026-12-08T08:00:30Z', '2026-12-08T09:00:30Z'
);

DO $$
DECLARE
    rejected_constraint text;
BEGIN
    BEGIN
        INSERT INTO applications (
            application_id, job_id, name, email, cv_text, cv_sha256,
            job_version, applied_at
        ) VALUES (
            'app-2', 2001, 'Sara Duplicate', 'sara@example.com', 'Duplicate',
            repeat('b', 64), 1, '2026-12-08T08:01:00Z'
        );
        RAISE EXCEPTION 'duplicate e-mail was accepted';
    EXCEPTION WHEN unique_violation THEN
        NULL;
    END;

    BEGIN
        INSERT INTO applications (
            application_id, job_id, name, email, cv_text, cv_sha256,
            years_experience, job_version, applied_at
        ) VALUES (
            'app-3', 2001, 'Invalid Experience', 'other@example.com', 'Invalid',
            repeat('c', 64), 61, 1, '2026-12-08T08:02:00Z'
        );
        RAISE EXCEPTION 'out-of-range experience was accepted';
    EXCEPTION WHEN check_violation THEN
        NULL;
    END;

    BEGIN
        INSERT INTO applications (
            application_id, job_id, name, email, cv_text, cv_sha256,
            job_version, applied_at
        ) VALUES (
            'app-4', 9999, 'Missing Job', 'missing@example.com', 'Invalid',
            repeat('d', 64), 1, '2026-12-08T08:03:00Z'
        );
        RAISE EXCEPTION 'missing job foreign key was accepted';
    EXCEPTION WHEN foreign_key_violation THEN
        NULL;
    END;

    BEGIN
        INSERT INTO applications (
            application_id, job_id, name, email, cv_text, cv_sha256,
            processing_status, score, breakdown, job_version, scored_version,
            applied_at, scored_at
        ) VALUES (
            'app-5', 2001, 'Incomplete Scored', 'incomplete@example.com', 'Invalid',
            repeat('e', 64), 'SCORED', 75.00, '{}', 1, 1,
            '2026-12-08T08:04:00Z', NULL
        );
        RAISE EXCEPTION 'incomplete SCORED row was accepted';
    EXCEPTION WHEN check_violation THEN
        GET STACKED DIAGNOSTICS rejected_constraint = CONSTRAINT_NAME;
        IF rejected_constraint <> 'ck_applications_score_state' THEN
            RAISE EXCEPTION 'expected ck_applications_score_state, got %', rejected_constraint;
        END IF;
        RAISE NOTICE 'incomplete SCORED row rejected by %', rejected_constraint;
    END;
END $$;

INSERT INTO job_changes (job_id, seq, type, payload)
VALUES (2001, 1, 'JOB_UPDATED', '{"version":2}');

DELETE FROM jobs WHERE job_id = 2001;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM applications WHERE job_id = 2001) THEN
        RAISE EXCEPTION 'applications did not cascade on job deletion';
    END IF;
    IF EXISTS (SELECT 1 FROM job_changes WHERE job_id = 2001) THEN
        RAISE EXCEPTION 'job changes did not cascade on job deletion';
    END IF;
END $$;

SELECT 'constraint and foreign-key checks passed' AS result;
