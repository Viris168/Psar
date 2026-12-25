-- The relay may publish twice. Only the consumer's transaction can claim a database effect.
CREATE TABLE outbox_events (
    id              UUID PRIMARY KEY,
    aggregate_type  VARCHAR(64) NOT NULL,
    aggregate_id    BIGINT NOT NULL CHECK (aggregate_id > 0),
    event_type      VARCHAR(100) NOT NULL,
    schema_version  INTEGER NOT NULL CHECK (schema_version > 0),
    payload         JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    status          VARCHAR(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','SENT','FAILED')),
    attempts        INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    created_at      TIMESTAMPTZ NOT NULL,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    claim_token     UUID,
    lease_until     TIMESTAMPTZ,
    sent_at         TIMESTAMPTZ,
    last_error      VARCHAR(500),
    CHECK ((claim_token IS NULL) = (lease_until IS NULL)),
    CHECK (status = 'PENDING' OR claim_token IS NULL),
    CHECK ((status = 'SENT') = (sent_at IS NOT NULL))
);
CREATE INDEX idx_outbox_due ON outbox_events (next_attempt_at, created_at, id) WHERE status = 'PENDING';

CREATE TABLE processed_messages (
    consumer_name VARCHAR(100) NOT NULL,
    event_id      UUID NOT NULL,
    processed_at  TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (consumer_name, event_id)
);

-- A scheduler can retry a scan with a different event UUID. Keep the business occurrence separately.
CREATE TABLE job_occurrences (
    id              BIGSERIAL PRIMARY KEY,
    job_name        VARCHAR(64) NOT NULL,
    target_id       BIGINT NOT NULL,
    occurrence_key  VARCHAR(150) NOT NULL,
    scheduled_at    TIMESTAMPTZ NOT NULL,
    completed_at    TIMESTAMPTZ,
    UNIQUE (job_name, target_id, occurrence_key)
);
CREATE INDEX idx_job_outstanding ON job_occurrences (job_name, target_id) WHERE completed_at IS NULL;

CREATE TABLE promotion_broadcasts (
    id              BIGSERIAL PRIMARY KEY,
    promotion_id    BIGINT NOT NULL REFERENCES promotions(id),
    campaign_key    VARCHAR(150) NOT NULL,
    last_user_id    BIGINT NOT NULL DEFAULT 0,
    completed_at    TIMESTAMPTZ,
    UNIQUE (promotion_id, campaign_key)
);

-- APP and TELEGRAM delivery claims share the same logical key but complete independently.
CREATE TABLE notification_deliveries (
    id              BIGSERIAL PRIMARY KEY,
    notification_id BIGINT REFERENCES notifications(id) ON DELETE SET NULL,
    user_id         BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    channel         VARCHAR(10) NOT NULL CHECK (channel IN ('APP','TELEGRAM')),
    delivery_key    VARCHAR(200) NOT NULL,
    status          VARCHAR(12) NOT NULL DEFAULT 'PENDING'
                    CHECK (status IN ('PENDING','SENDING','SENT','FAILED','UNKNOWN','SKIPPED')),
    attempts        INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (delivery_key, user_id, channel)
);
CREATE INDEX idx_delivery_status ON notification_deliveries (channel, status, updated_at);

-- Updating or deleting a cart line does not reliably touch the JPA parent. Start existing carts
-- at migration time so the first reminder scan cannot immediately contact old customers.
ALTER TABLE carts ADD COLUMN last_activity_at TIMESTAMPTZ NOT NULL DEFAULT NOW();
CREATE INDEX idx_carts_last_activity ON carts (last_activity_at, id);
