\set ON_ERROR_STOP on

INSERT INTO jobs (job_id, title, description, requirements, weights)
VALUES (3001, 'Plan Test', 'Plan Test', '{}', '{}');

INSERT INTO applications (
    application_id, job_id, name, email, cv_text, cv_sha256, processing_status,
    score, breakdown, job_version, scored_version, applied_at, scored_at
)
SELECT
    'plan-' || n,
    3001,
    'Candidate ' || n,
    'candidate-' || n || '@example.com',
    'CV',
    repeat('e', 64),
    'SCORED',
    (n % 101)::numeric(5,2),
    '{}',
    1,
    1,
    '2026-12-08T08:00:00Z'::timestamptz + (n || ' seconds')::interval,
    '2026-12-08T09:00:00Z'::timestamptz
FROM generate_series(1, 2000) AS n;

ANALYZE applications;

SELECT 'normal planner (default enable_seqscan setting)' AS plan_case;
SHOW enable_seqscan;
EXPLAIN (ANALYZE, COSTS OFF)
SELECT application_id, score
  FROM applications
 WHERE job_id = 3001
   AND knocked_out = false
   AND processing_status = 'SCORED'
 ORDER BY score DESC, applied_at ASC, application_id ASC
 LIMIT 20;

SELECT 'forced diagnostic: proves index usability, not normal planner preference or performance' AS plan_case;
SET enable_seqscan = off;
EXPLAIN (ANALYZE, COSTS OFF)
SELECT application_id, score
  FROM applications
 WHERE job_id = 3001
   AND knocked_out = false
   AND processing_status = 'SCORED'
 ORDER BY score DESC, applied_at ASC, application_id ASC
 LIMIT 20;
RESET enable_seqscan;
SHOW enable_seqscan;

SELECT 'query-plan review completed; compare normal and forced plans above' AS result;
