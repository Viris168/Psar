-- V7: points, rewards and reward vouchers (Phase 7)
-- NEVER edit this file after it has run. Add V{n}__*.sql instead.

-- How many points a delivered order earns: the highest active rule whose min_amount the order's
-- (total - delivery fee) is strictly greater than. member_points apply from Phase 8 (subscriptions).
CREATE TABLE point_rules (
    id             BIGSERIAL      PRIMARY KEY,
    min_amount     NUMERIC(12, 2) NOT NULL UNIQUE CHECK (min_amount >= 0),
    points         INT            NOT NULL CHECK (points >= 0),
    member_points  INT            NOT NULL CHECK (member_points >= 0),
    is_active      BOOLEAN        NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ
);

-- PRD §3.9: > $50 → 1 point (members 2), > $100 → 5 points (members 5). Editable by ADMIN.
INSERT INTO point_rules (min_amount, points, member_points) VALUES (50.00, 1, 2), (100.00, 5, 5);

-- The rewards catalog. FREE_PRODUCT needs product_id, DISCOUNT_VOUCHER needs discount_amount, FREE_DELIVERY
-- neither. stock NULL = unlimited; it only ever goes down through an atomic UPDATE when redeeming.
CREATE TABLE rewards (
    id                  BIGSERIAL      PRIMARY KEY,
    public_id           UUID           NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    name                VARCHAR(150)   NOT NULL,
    description         TEXT,
    image_url           VARCHAR(500),
    points_cost         INT            NOT NULL CHECK (points_cost > 0),
    reward_type         VARCHAR(20)    NOT NULL,
    product_id          BIGINT         REFERENCES products (id),
    discount_amount     NUMERIC(12, 2),
    stock               INT            CHECK (stock >= 0),
    voucher_valid_days  INT            NOT NULL DEFAULT 30 CHECK (voucher_valid_days >= 1),
    is_active           BOOLEAN        NOT NULL DEFAULT TRUE,
    created_by          BIGINT         NOT NULL REFERENCES users (id),
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ,
    CONSTRAINT chk_rewards_type CHECK (reward_type IN ('FREE_PRODUCT', 'DISCOUNT_VOUCHER', 'FREE_DELIVERY')),
    CONSTRAINT chk_rewards_product CHECK ((reward_type = 'FREE_PRODUCT') = (product_id IS NOT NULL)),
    CONSTRAINT chk_rewards_discount CHECK ((reward_type = 'DISCOUNT_VOUCHER') = (discount_amount IS NOT NULL)),
    CONSTRAINT chk_rewards_discount_positive CHECK (discount_amount IS NULL OR discount_amount > 0)
);

-- A redeemed reward = a voucher. The reward's name, type, product and amount are copied, so editing the reward
-- never changes a voucher someone already has. USED ⇔ used_order_id is set; a cancelled order gives it back.
CREATE TABLE reward_redemptions (
    id               BIGSERIAL      PRIMARY KEY,
    public_id        UUID           NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    user_id          BIGINT         NOT NULL REFERENCES users (id),
    reward_id        BIGINT         NOT NULL REFERENCES rewards (id),
    reward_name      VARCHAR(150)   NOT NULL,
    reward_type      VARCHAR(20)    NOT NULL,
    product_id       BIGINT         REFERENCES products (id),
    discount_amount  NUMERIC(12, 2),
    points_used      INT            NOT NULL CHECK (points_used > 0),
    voucher_code     VARCHAR(30)    NOT NULL UNIQUE,
    status           VARCHAR(20)    NOT NULL DEFAULT 'AVAILABLE',
    used_order_id    BIGINT         REFERENCES orders (id),
    expires_at       TIMESTAMPTZ    NOT NULL,
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ,
    CONSTRAINT chk_reward_redemptions_type CHECK (reward_type IN ('FREE_PRODUCT', 'DISCOUNT_VOUCHER', 'FREE_DELIVERY')),
    CONSTRAINT chk_reward_redemptions_product CHECK ((reward_type = 'FREE_PRODUCT') = (product_id IS NOT NULL)),
    CONSTRAINT chk_reward_redemptions_discount CHECK ((reward_type = 'DISCOUNT_VOUCHER') = (discount_amount IS NOT NULL)),
    CONSTRAINT chk_reward_redemptions_code CHECK (voucher_code ~ '^[A-Z0-9-]{4,30}$'),
    CONSTRAINT chk_reward_redemptions_status CHECK (status IN ('AVAILABLE', 'USED', 'EXPIRED')),
    CONSTRAINT chk_reward_redemptions_used CHECK ((status = 'USED') = (used_order_id IS NOT NULL))
);

CREATE INDEX idx_reward_redemptions_user_status ON reward_redemptions (user_id, status);
CREATE INDEX idx_reward_redemptions_status_expires ON reward_redemptions (status, expires_at);

-- The points ledger: every change of a customer's points, signed. Rows that add points (EARN, ADJUST +) are
-- "lots": remaining = how many of them are still unspent, expires_at = when the rest expires. Spending takes
-- the lots that expire first. Append-only except remaining. user_profiles.points_balance = SUM(points).
CREATE TABLE point_transactions (
    id             BIGSERIAL    PRIMARY KEY,
    user_id        BIGINT       NOT NULL REFERENCES users (id),
    type           VARCHAR(20)  NOT NULL,
    points         INT          NOT NULL,
    remaining      INT,
    order_id       BIGINT       REFERENCES orders (id),
    redemption_id  BIGINT       REFERENCES reward_redemptions (id),
    note           VARCHAR(500),
    expires_at     TIMESTAMPTZ,
    created_by     BIGINT       REFERENCES users (id),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_point_transactions_type CHECK (type IN ('EARN', 'REDEEM', 'EXPIRE', 'REFUND', 'ADJUST')),
    -- a refund that finds nothing left to take back is recorded with 0 (and why, in the note)
    CONSTRAINT chk_point_transactions_sign CHECK (CASE type
        WHEN 'EARN' THEN points > 0
        WHEN 'REFUND' THEN points <= 0
        WHEN 'ADJUST' THEN points <> 0
        ELSE points < 0 END),
    CONSTRAINT chk_point_transactions_lot CHECK ((points > 0) = (remaining IS NOT NULL)
        AND (points > 0) = (expires_at IS NOT NULL)),
    CONSTRAINT chk_point_transactions_remaining CHECK (remaining IS NULL OR remaining BETWEEN 0 AND points),
    CONSTRAINT chk_point_transactions_order CHECK (type NOT IN ('EARN', 'REFUND') OR order_id IS NOT NULL),
    CONSTRAINT chk_point_transactions_redemption CHECK (type <> 'REDEEM' OR redemption_id IS NOT NULL)
);

-- an order earns once and is reversed once
CREATE UNIQUE INDEX uq_point_transactions_earn_order ON point_transactions (order_id) WHERE type = 'EARN';
CREATE UNIQUE INDEX uq_point_transactions_refund_order ON point_transactions (order_id) WHERE type = 'REFUND';
CREATE INDEX idx_point_transactions_user_created ON point_transactions (user_id, created_at);
-- spending (FIFO per user) and the expiry job
CREATE INDEX idx_point_transactions_user_lots ON point_transactions (user_id, expires_at) WHERE remaining > 0;
CREATE INDEX idx_point_transactions_lots_expiry ON point_transactions (expires_at) WHERE remaining > 0;

ALTER TABLE orders
    ADD COLUMN reward_redemption_id  BIGINT   REFERENCES reward_redemptions (id),
    ADD COLUMN is_member_order       BOOLEAN  NOT NULL DEFAULT FALSE,
    ADD COLUMN points_earned         INT      NOT NULL DEFAULT 0 CHECK (points_earned >= 0);
