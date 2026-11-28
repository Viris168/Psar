-- V8: subscription plans and customers' subscription periods (Phase 8)
-- NEVER edit this file after it has run. Add V{n}__*.sql instead.

-- for the "periods of one customer never overlap" exclusion constraint (user_id = … AND range && …)
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- What customers can buy. Editing a plan never changes a period someone already bought (they keep snapshots).
CREATE TABLE subscription_plans (
    id                  BIGSERIAL      PRIMARY KEY,
    public_id           UUID           NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    name                VARCHAR(100)   NOT NULL UNIQUE,
    duration_months     INT            NOT NULL CHECK (duration_months IN (1, 12)),
    price               NUMERIC(12, 2) NOT NULL CHECK (price > 0),
    description         TEXT,
    free_city_delivery  BOOLEAN        NOT NULL DEFAULT TRUE,
    is_active           BOOLEAN        NOT NULL DEFAULT TRUE,
    created_by          BIGINT         REFERENCES users (id),
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ
);

-- PRD §3.10 / §7.2. Fixed public ids so tests can put them back after editing them.
INSERT INTO subscription_plans (public_id, name, duration_months, price, description) VALUES
    ('00000000-0000-4000-8000-000000000801', 'Monthly', 1, 4.99,
     'Free city delivery, member points and members-only promotions for 1 month'),
    ('00000000-0000-4000-8000-000000000812', 'Yearly', 12, 49.99,
     'Free city delivery, member points and members-only promotions for 12 months');

-- One row per purchase ("period"). PENDING = waiting for its KHQR payment (expires_at); ACTIVE = paid and not
-- ended (a renewal bought early is ACTIVE with a future start_date: it starts when the current one ends);
-- EXPIRED = ended; CANCELLED = never paid, or cancelled by an admin (cancelled_by set) after paying.
-- A customer is a member at t ⇔ an ACTIVE row with start_date <= t < end_date.
CREATE TABLE user_subscriptions (
    id                  BIGSERIAL      PRIMARY KEY,
    public_id           UUID           NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    user_id             BIGINT         NOT NULL REFERENCES users (id),
    plan_id             BIGINT         NOT NULL REFERENCES subscription_plans (id),
    plan_name           VARCHAR(100)   NOT NULL,
    duration_months     INT            NOT NULL CHECK (duration_months IN (1, 12)),
    price_paid          NUMERIC(12, 2) NOT NULL CHECK (price_paid > 0),
    free_city_delivery  BOOLEAN        NOT NULL,
    status              VARCHAR(20)    NOT NULL DEFAULT 'PENDING',
    expires_at          TIMESTAMPTZ,
    start_date          TIMESTAMPTZ,
    end_date            TIMESTAMPTZ,
    paid_at             TIMESTAMPTZ,
    reminder_sent_at    TIMESTAMPTZ,
    cancelled_at        TIMESTAMPTZ,
    cancelled_by        BIGINT         REFERENCES users (id),
    cancel_reason       VARCHAR(500),
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ,
    CONSTRAINT chk_user_subscriptions_status CHECK (status IN ('PENDING', 'ACTIVE', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT chk_user_subscriptions_pending CHECK (status <> 'PENDING'
        OR (expires_at IS NOT NULL AND start_date IS NULL AND end_date IS NULL AND paid_at IS NULL)),
    CONSTRAINT chk_user_subscriptions_period CHECK (status NOT IN ('ACTIVE', 'EXPIRED')
        OR (start_date IS NOT NULL AND end_date IS NOT NULL AND paid_at IS NOT NULL)),
    CONSTRAINT chk_user_subscriptions_dates CHECK (end_date IS NULL OR start_date IS NULL OR end_date > start_date),
    CONSTRAINT chk_user_subscriptions_dates_together CHECK ((start_date IS NULL) = (end_date IS NULL)),
    CONSTRAINT chk_user_subscriptions_cancelled CHECK (status = 'CANCELLED' OR cancelled_at IS NULL),
    -- [start, end) ranges: a renewal starting exactly when the current period ends does not overlap it
    CONSTRAINT ex_user_subscriptions_no_overlap EXCLUDE USING gist
        (user_id WITH =, tstzrange(start_date, end_date) WITH &&) WHERE (status = 'ACTIVE')
);

-- one unpaid purchase per customer at a time
CREATE UNIQUE INDEX uq_user_subscriptions_one_pending ON user_subscriptions (user_id) WHERE status = 'PENDING';
CREATE INDEX idx_user_subscriptions_user_status ON user_subscriptions (user_id, status);
-- the expiry / reminder job and the unpaid-expiry job
CREATE INDEX idx_user_subscriptions_status_end ON user_subscriptions (status, end_date);
CREATE INDEX idx_user_subscriptions_status_expires ON user_subscriptions (status, expires_at);

-- A payment belongs to exactly one order or one subscription period.
ALTER TABLE payments
    ADD COLUMN user_subscription_id BIGINT REFERENCES user_subscriptions (id),
    DROP CONSTRAINT chk_payments_order,
    ADD CONSTRAINT chk_payments_target CHECK (
        (payment_type = 'ORDER' AND order_id IS NOT NULL AND user_subscription_id IS NULL)
        OR (payment_type = 'SUBSCRIPTION' AND user_subscription_id IS NOT NULL AND order_id IS NULL));

CREATE INDEX idx_payments_user_subscription_id ON payments (user_subscription_id);
