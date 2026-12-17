-- Bonus features previously kept in memory (lost on restart). All rows cascade with their job/application.

CREATE TABLE interviews (
    interview_id   VARCHAR(40)  PRIMARY KEY,
    application_id VARCHAR(64)  NOT NULL REFERENCES applications (application_id) ON DELETE CASCADE,
    interviewer    VARCHAR(120) NOT NULL,
    scheduled_at   TIMESTAMPTZ  NOT NULL,
    meeting_link   VARCHAR(500) NOT NULL DEFAULT '',
    notes          TEXT         NOT NULL DEFAULT '',
    status         VARCHAR(10)  NOT NULL DEFAULT 'SCHEDULED',
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_interviews_status CHECK (status IN ('SCHEDULED', 'COMPLETED', 'CANCELLED'))
);
CREATE INDEX ix_interviews_application ON interviews (application_id);
CREATE INDEX ix_interviews_scheduled ON interviews (scheduled_at);

CREATE TABLE status_tokens (
    token_hash     CHAR(64)    PRIMARY KEY,   -- SHA-256 of the token; the token itself is never stored
    application_id VARCHAR(64) NOT NULL REFERENCES applications (application_id) ON DELETE CASCADE,
    issued_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at     TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_status_tokens_application ON status_tokens (application_id);

CREATE TABLE webhooks (
    webhook_id  VARCHAR(40)  PRIMARY KEY,
    job_id      BIGINT       NOT NULL REFERENCES jobs (job_id) ON DELETE CASCADE,
    url         VARCHAR(500) NOT NULL,
    events      TEXT[]       NOT NULL,
    secret      VARCHAR(64)  NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX ix_webhooks_job ON webhooks (job_id);

CREATE TABLE webhook_deliveries (
    delivery_id  BIGSERIAL    PRIMARY KEY,
    webhook_id   VARCHAR(40)  NOT NULL REFERENCES webhooks (webhook_id) ON DELETE CASCADE,
    event_type   VARCHAR(32)  NOT NULL,
    event_seq    BIGINT,
    attempts     SMALLINT     NOT NULL,
    status_code  INTEGER,
    succeeded    BOOLEAN      NOT NULL,
    error        VARCHAR(300),
    delivered_at TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX ix_webhook_deliveries_webhook ON webhook_deliveries (webhook_id, delivered_at DESC);
