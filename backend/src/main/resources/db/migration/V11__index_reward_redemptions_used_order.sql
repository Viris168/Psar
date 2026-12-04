-- V11: index for giving a voucher back when its order is cancelled, expires or is refunded
-- NEVER edit this file after it has run. Add V{n}__*.sql instead.

-- RewardRedemptionRepository.giveBack finds the voucher by used_order_id; without this it scans every redemption.
-- Partial: only USED vouchers have used_order_id set (chk_reward_redemptions_used), and only those are looked up.
CREATE INDEX idx_reward_redemptions_used_order_id ON reward_redemptions (used_order_id)
    WHERE used_order_id IS NOT NULL;
