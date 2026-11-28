# Task 7 — Phase 7: Points & rewards (3 agents in parallel)

Customers earn points when an order is **DELIVERED** (by the admin's point rules), lose them again if it is
refunded, and points expire 1 year after they were earned. They spend points on rewards (free product, discount
voucher, free delivery); redeeming gives a **voucher code** they use at checkout — the third discount slot
(**one reward voucher per order**, after item promotions and the order promotion; total never below $0).

Already done (on `main`): Phases 1–6 (users, catalog & inventory, audit & notifications, cart / checkout /
orders, KHQR payments, promotions & coupons). Same workflow as `task/task6.md`.

Read first: `CLAUDE.md` (**Pricing order**, "Points are awarded only at DELIVERED"), `PRD.md` §3.9 Points and
rewards and §7 (assumptions 1 and 6), `architecture.md` §4.2 (Points & rewards tables), §5.3 (DELIVERED → points),
§5.4 (refund → points REFUND), §5.5 (pricing and the points formula), §7 (expiry job).

**Not in this phase:** member points actually applying (Phase 8 has subscriptions; until then
`is_member_order` is always false, so `member_points` is saved but never used), RabbitMQ queues for awarding /
notifying (Phase 9 — in-process now), Telegram notifications, the dashboard, frontend screens, a customer
cancelling an unused voucher to get points back.

---

## How the work is split

| | Agent A — Points ledger | Agent B — Rewards & redemption | Agent C — Vouchers at checkout |
|---|---|---|---|
| Branch | `task7/agent-a-points` | `task7/agent-b-rewards` | `task7/agent-c-vouchers` |
| Builds | point rules admin, earn at DELIVERED, reverse on refund, FIFO spending, expiry job, admin adjust, my points | rewards admin + catalog, redeem → voucher (atomic points + stock), my vouchers, voucher expiry job | reward slot in `PricingCalculator`, voucher in quote / checkout, atomic use, release on cancel, order snapshot |

**Step 0** (lead, on `main`) adds the tables, entities and the contracts below, so no agent waits. Step 0's
`PointsLedger.spend` already works (atomic balance, one REDEEM row), so B can test redeeming before A's FIFO lands.

---

## Permissions (PRD §2.1)

| Feature | ADMIN | MANAGER | STAFF | CUSTOMER |
|---|---|---|---|---|
| Point rules, rewards (create / edit / deactivate) | ✅ | ❌ | ❌ | ❌ |
| Adjust a customer's points (with a reason, audited) | ✅ | ❌ | ❌ | ❌ |
| See a customer's points history | ✅ | ✅ | ❌ | ❌ |
| Rewards catalog (active rewards) | public | | | |
| My points, history, redeem, my vouchers, use a voucher | — | — | — | ✅ |

---

## Points rules (PRD §3.9, `architecture.md` §5.5)

```
earned at DELIVERED  = the highest active point rule where (order total − delivery fee) > min_amount
                       → member_points if is_member_order (Phase 8; false now) else points; no rule → 0
                       (strictly greater: an order of exactly $50.00 does not reach "> $50")
EARN row              points = +earned, remaining = earned, expires_at = delivered_at + 1 year
spend (redeem)        oldest-expiring EARN / ADJUST(+) rows first (FIFO by expires_at, then id); their
                       remaining goes down; one REDEEM row −cost
expiry (daily 00:10)  every EARN / ADJUST(+) row past expires_at with remaining > 0 → EXPIRE row −remaining,
                       remaining = 0
refund (DELIVERED → REFUNDED)
                      REFUND row −earned: take the order's own EARN row's remaining first, then FIFO;
                       if the customer already spent them, the balance stops at 0 (never negative) and the
                       part that couldn't be taken back is written in the row's note
balance               user_profiles.points_balance = Σ point_transactions.points, changed only by the atomic
                       UPDATE … WHERE points_balance + :delta >= 0, in the same transaction as the ledger row
```
Seed rules (editable by ADMIN): `> $50 → 1 (member 2)`, `> $100 → 5 (member 5)`.

## Voucher rules (the third discount slot)

```
one voucher per order, the customer's own, AVAILABLE, not expired (voucher_code case-insensitive)
  DISCOUNT_VOUCHER  discount_amount off, never more than what is left of the products
                    (subtotal − item discounts − order discount)
  FREE_PRODUCT      the reward's product must be in the cart: one unit's price off that line,
                    never more than what is left of that line after its item promotion
  FREE_DELIVERY     delivery fee → 0 (stacking with a FREE_DELIVERY promotion gives nothing — see below)
reward discount never touches the delivery fee (except FREE_DELIVERY); points are then on total − fee
a voucher that gives $0 (wrong product, fee already 0, nothing left to discount) → quote explains,
  checkout 422 VOUCHER_INVALID, so the customer doesn't waste it
checkout: AVAILABLE → USED (atomic, used_order_id); cancel / expiry / refund → AVAILABLE again
  (or EXPIRED if it has passed expires_at)
```

---

## Step 0 — shared contract ✅ done (on `main`)

Already built and tested. Every agent builds on these files and **must not change them**.

**Things to know before you start:**
- **Read-only columns in JPA** (like `promotions.used_count`): `user_profiles.points_balance`, `rewards.stock`,
  `reward_redemptions.status` / `used_order_id`. Saving a stale entity never overwrites them. They change only
  through the atomic queries: `UserProfileRepository.changePoints` (via `UserPointsService.change`),
  `RewardRepository.takeOne` / `setStock`, `RewardRedemptionRepository.markUsed(id, orderId, now)` /
  `giveBack(orderId, now)`. Agents may **add** queries (e.g. B's voucher expiry, A's lot queries); don't change
  these. Reload an entity to see the new value. None of them clears the persistence context.
- **`UserPointsService.change(userId, delta)`** is `Propagation.MANDATORY` (always inside the ledger's
  transaction). Its UPDATE locks the customer's profile row, so two spends of one customer run one after the
  other: do the balance change **first**, then touch the lots.
- **Ledger rows** are built with `PointTransaction.lot(...)` (EARN / ADJUST +: `remaining` = points, an
  `expiresAt`) and `PointTransaction.debit(...)` (pass the positive number taken; stored negative).
  `lot.take(n)` lowers `remaining` and returns what it took. `PointsLedger.lotExpiry(now)` = one calendar year
  (UTC). A REFUND row may be 0 points (nothing left to take back; say why in the note).
- **`PointsLedger.spend` and `adjust` already work** (balance + one row) but don't touch the lots yet: Agent A
  adds FIFO. `earnForOrder` / `reverseForOrder` return 0 until Agent A. `earnForOrder` (A) publishes
  `loyalty.event.PointsEarnedEvent(userId, orderId, points)` when > 0.
- **Wiring done in Step 0:** `OrderWorkflow.move` — DELIVERED: `orders.points_earned = earnForOrder(orderId,
  userId, total − delivery fee (≥ 0), is_member_order, now)`; REFUNDED: `reverseForOrder`; CANCELLED and
  REFUNDED: `VoucherUsageService.release(orderId, now)` (next to the promotions' release).
  `CheckoutQuoteService.price(..., couponCode, voucherCode)` calls `VoucherService.forCheckout` and passes
  `PricingInput.Voucher`; `PricedCart.voucher()` keeps the `VoucherCheck`. Checkout calls
  `VoucherUsageService.claim(redemptionId, orderId, now)` and sets `orders.reward_redemption_id` **only when
  `pricing.voucherStatus() == APPLIED`**. The quote takes `?voucherCode=`, `CheckoutRequest.voucherCode` (max 30).
- **Not wired yet (Agent C):** checkout throwing 422 `VOUCHER_INVALID` for a `problem` or `NO_BENEFIT`, the
  quote response's voucher section, the voucher in order detail.
- **Voucher codes:** `RewardRedemption.normaliseCode` trims + upper-cases; the DB enforces `^[A-Z0-9-]{4,30}$`
  and UNIQUE. Fixture codes are `TEST-xxxxxxxx`; Agent B's real ones `PSAR-xxxxxxxx`.
- **Shared test state:** `IntegrationTest` puts the two seeded point rules back after every test (and still
  deactivates promotions), so a test may add or change rules. Everything else you create stays: use your own
  customers and rewards.
- **Fixtures:** `LoyaltyFixtures` (bean in every `IntegrationTest`): `rule(min, points, memberPoints)` (not
  50.00 / 100.00), `givePoints(customer, points[, expiresAt])` (a real lot + balance), `balance`, `ledgerSum`,
  `transactions` (newest first), `discountReward(cost, amount, stock)`, `freeProductReward(cost, product)`,
  `freeDeliveryReward(cost)`, `reward(type, cost, customize)`, `voucher(customer, reward[, expiresAt])`
  (AVAILABLE; points not taken), `markUsed(voucher, order)`, `markExpired(voucher)`, `reload`, `uniqueCode()`.

### 1. `V7__points_and_rewards.sql`
- `point_rules`: `id`, `min_amount` NUMERIC (≥ 0, UNIQUE), `points` INT ≥ 0, `member_points` INT ≥ 0,
  `is_active`, timestamps. Seeded with the two rules above.
- `point_transactions` (append-only except `remaining`): `id`, `user_id` → users, `type`
  (`EARN`/`REDEEM`/`EXPIRE`/`REFUND`/`ADJUST`), `points` INT ≠ 0 (±), `remaining` INT NULL (only for rows that
  add points: `0 <= remaining <= points`), `order_id` NULL → orders, `redemption_id` NULL → reward_redemptions,
  `note`, `expires_at` NULL, `created_by` NULL → users, `created_at`. CHECKs by type (EARN / ADJUST+ have
  `remaining` and `expires_at`; REDEEM / EXPIRE / REFUND are negative). Partial UNIQUE `(order_id) WHERE type =
  'EARN'` and `(order_id) WHERE type = 'REFUND'` (once per order). Indexes `(user_id, created_at)`,
  `(user_id, expires_at) WHERE remaining > 0`, `(expires_at) WHERE remaining > 0`.
- `rewards`: `id`, `public_id`, `name`, `description`, `image_url`, `points_cost` > 0, `reward_type`
  (`FREE_PRODUCT`/`DISCOUNT_VOUCHER`/`FREE_DELIVERY`), `product_id` NULL → products (required for FREE_PRODUCT
  only), `discount_amount` NULL (> 0, required for DISCOUNT_VOUCHER only), `stock` NULL (≥ 0; null = unlimited),
  `voucher_valid_days` INT default 30 (≥ 1), `is_active`, `created_by`, timestamps.
- `reward_redemptions`: `id`, `public_id`, `user_id`, `reward_id`, `reward_name` (snapshot), `reward_type`,
  `product_id`, `discount_amount` (snapshots, so editing the reward never changes a voucher), `points_used`,
  `voucher_code` UNIQUE (upper-case `[A-Z0-9-]`), `status` (`AVAILABLE`/`USED`/`EXPIRED`), `used_order_id` NULL
  → orders, `expires_at`, `created_at`, `updated_at`. CHECK `status = 'USED'` ⇔ `used_order_id IS NOT NULL`.
  Indexes `(user_id, status)`, `(status, expires_at)`.
- `orders`: ADD `reward_redemption_id` NULL → reward_redemptions, `is_member_order` BOOLEAN default false,
  `points_earned` INT default 0.

### 2. Entities, enums, repositories (loyalty module) and contract changes elsewhere
- `PointRule`, `PointTransaction`, `PointTransactionType`, `Reward`, `RewardType`, `RewardRedemption`,
  `RedemptionStatus` and their repositories (agents may **add** query methods).
- `Order` gains `rewardRedemptionId`, `memberOrder`, `pointsEarned`.
- **User module:** `UserPointsService.change(userId, delta)` — atomic `UPDATE user_profiles SET points_balance =
  points_balance + :delta WHERE user_id = :id AND points_balance + :delta >= 0`; 0 rows → 409
  `INSUFFICIENT_POINTS`. `balance(userId)`. Done in Step 0 (the only writer of `points_balance`).
- `CheckoutRequest.voucherCode` (optional), quote `?voucherCode=`.

### 3. Contracts
- **Pricing (pure, Agent C)** — `PricingInput` gains `Voucher voucher` (null = none: `id`, `type`
  (`DISCOUNT_VOUCHER`/`FREE_PRODUCT`/`FREE_DELIVERY`), `discountAmount`, `productId`); `PricingResult` gains
  `voucherStatus` (`NONE`/`APPLIED`/`NO_BENEFIT`); `rewardDiscount` is filled. Step 0 version: ignores the voucher.
- **Ledger (Agent A)** — `loyalty.service.PointsLedger`, all `Propagation.MANDATORY`:
  `earnForOrder(orderId, userId, amountForPoints, member, now)` → points earned (0 if no rule),
  `reverseForOrder(orderId, now)`, `spend(userId, points, redemptionId, now)` (409 `INSUFFICIENT_POINTS`),
  `adjust(userId, delta, note, actorId, now)`. Step 0 versions: earn / reverse do nothing (return 0);
  **spend works** (atomic balance + one REDEEM row, no FIFO yet); adjust works the same simple way.
- **Workflow hooks (wired in Step 0)** — `OrderWorkflow.move`: DELIVERED → `PointsLedger.earnForOrder` (in the
  same transaction, so points can't be lost) and `orders.points_earned` set; REFUNDED → `reverseForOrder`;
  CANCELLED and REFUNDED → `VoucherUsageService.release`. `earnForOrder` publishes
  `PointsEarnedEvent(userId, orderId, points)`; after commit → notification (Agent A's listener).
- **Vouchers (Agent C)** — `loyalty.service.VoucherService.forCheckout(userId, code, now)` →
  `VoucherCheck(VoucherOffer offer, String code, String problem)` (unknown / not yours / used / expired →
  problem); `VoucherOffer(redemptionId, code, rewardName, type, discountAmount, productId)`.
  `VoucherUsageService.claim(redemptionId, orderId, now)` (`markUsed`: AVAILABLE and not expired; 0 rows → 409
  `VOUCHER_USED`, checkout rolls back) and `release(orderId, now)` (`giveBack`). Step 0 versions: no voucher
  found; claim / release no-ops. Checkout and the workflow already call them.
- New `ErrorCode`s: `INSUFFICIENT_POINTS` (409), `REWARD_OUT_OF_STOCK` (409), `VOUCHER_USED` (409),
  `VOUCHER_INVALID` (422). `NotificationType.POINTS_EARNED`; `AuditEntity.POINT_RULE`, `REWARD`,
  `POINTS_ADJUSTMENT`.

### 4. Test support
`LoyaltyFixtures` (see above) and `loyalty/service/Step0LoyaltySchemaTest`.

---

## File ownership

| File / area | Owner |
|---|---|
| Step 0 files (migration, entities, enums, repositories' existing methods, contract records and signatures, `UserPointsService`, the workflow / checkout calls, fixtures) | **lead only** |
| Body of `PointsLedger`; `AdminPointRuleController` + service; admin adjust + history endpoints; `PointsController` (my points); `PointsExpiryJob`; `PointsNotificationListener` | Agent A |
| `AdminRewardController` + service; public `RewardController`; `RedemptionService` (redeem); `VoucherController` (my vouchers); `VoucherExpiryJob` | Agent B |
| Reward slot in `PricingCalculator.price` and its tests; bodies of `VoucherService.forCheckout`, `VoucherUsageService`; voucher in `CheckoutQuoteService` / quote response / checkout 422; voucher in order detail responses | Agent C |
| `SecurityConfig`, `common/exception/**`, Flyway | **lead only** |

---

## Agent A — Points ledger

### Build
- **`PointsLedger`** exactly as **Points rules**: earn (highest active rule, strictly greater, member flag),
  FIFO spend across lots, reverse on refund (never below 0, shortfall in the note), adjust (+ creates a lot that
  expires in 1 year, − spends FIFO). Every change = one ledger row + `UserPointsService.change` in the same
  transaction; balance always equals the ledger sum.
- **Point rules** `/api/admin/point-rules` (ADMIN): list, create, update, deactivate; `min_amount` unique (409),
  points ≥ 0; audit rows.
- **Admin** `POST /api/admin/users/{publicId}/points` (ADMIN, `{delta, note}` — note required, audited) and
  `GET /api/admin/users/{publicId}/points` (ADMIN, MANAGER: balance + paginated history).
- **Customer** `GET /api/points` (balance, points expiring in the next 30 days and when) and
  `GET /api/points/transactions` (paginated, newest first; order number / reward name, never internal ids).
- **`PointsExpiryJob`** daily 00:10 + `@SchedulerLock`: finds expired lots, expires each user in its own
  transaction (idempotent: a lot with `remaining = 0` is skipped).
- **`PointsNotificationListener`**: `PointsEarnedEvent` → `POINTS_EARNED` to the customer (only if > 0).

### Tests (at least)
- `earnForOrder_rules_highestStrictlyGreater` ($50.00 → 0, $50.01 → 1, $100.01 → 5; inactive rule ignored)
- `earnForOrder_twice_onlyOnce`, `deliver_pointsEarnedAndNotified`, `refundDelivered_pointsReversed`
- `refund_afterPointsSpent_balanceStopsAtZero`, `spend_fifoOldestExpiryFirst`
- `expiryJob_expiredLotsOnly_balanceMatchesLedger`, `adjust_negativeBelowZero_409`
- `pointRules_manager_403`, `adjust_requiresNote_422`, `myPoints_otherCustomersNotVisible`

---

## Agent B — Rewards & redemption

### Build
- **Rewards** `/api/admin/rewards` (ADMIN): CRUD + deactivate, validation per type (FREE_PRODUCT needs an
  existing product public id, DISCOUNT_VOUCHER an amount > 0, FREE_DELIVERY neither), `stock` ≥ 0 or null,
  audit rows. Public `GET /api/rewards`: active rewards (stock 0 shown as out of stock), never internal ids.
- **Redeem** `POST /api/rewards/{publicId}/redeem` (CUSTOMER): in one transaction — reward active, stock left
  (atomic `UPDATE rewards SET stock = stock - 1 WHERE id = :id AND (stock IS NULL OR stock > 0)` → 409
  `REWARD_OUT_OF_STOCK`), `PointsLedger.spend` (409 `INSUFFICIENT_POINTS`), a `reward_redemptions` row with
  snapshots, a unique voucher code (`PSAR-` + 8 random characters, retry on collision) and
  `expires_at = now + voucher_valid_days`. Any failure → nothing changes.
- **My vouchers** `GET /api/vouchers?status=` (paginated; code, reward, status, expires at, order number if used).
- **`VoucherExpiryJob`** daily 00:10 + `@SchedulerLock`: AVAILABLE past `expires_at` → EXPIRED (points are not
  given back).

### Tests (at least)
- `redeem_enoughPoints_voucherAndBalanceDown`, `redeem_notEnoughPoints_409NothingChanged`
- **`redeem_stockThree_tenCustomersConcurrently_exactlyThree`**
- **`redeem_balanceForThree_tenConcurrentRedeems_exactlyThree`** (one customer, the balance never below 0)
- `rewards_eachTypeValidated`, `rewards_manager_403`, `publicRewards_inactiveHidden`
- `voucherExpiryJob_availablePastExpiry_expired`, `myVouchers_othersNotVisible`

---

## Agent C — Vouchers at checkout

### Build
- **Pricing**: the reward slot in `PricingCalculator.price`, exactly as **Voucher rules**, after the order slot;
  `voucherStatus`; total ≥ 0. Pure JUnit tests, ArchUnit `pricingIsPureLogic` still holds.
- **`VoucherService.forCheckout`**: the customer's own AVAILABLE, unexpired voucher (case-insensitive code);
  otherwise a clear `problem` (another customer's code is "not found", never "belongs to someone else").
- **Quote** `?voucherCode=`: `rewardDiscount`, and `voucher: { code, applied, reason }` (200 when it doesn't
  apply). **Checkout**: problem or `NO_BENEFIT` → 422 `VOUCHER_INVALID`; then `VoucherUsageService.claim`
  (atomic, 409 `VOUCHER_USED`); `orders.reward_redemption_id`, `reward_discount`.
- **Release** on cancel / expiry / refund (once): AVAILABLE again, or EXPIRED if past its date.
- Order detail (customer and admin) shows the voucher used (code, reward name, discount).

### Tests (at least)
- pricing: each type; capped by what's left; with a coupon and item promotions; FREE_DELIVERY + free-delivery
  promotion → `NO_BENEFIT`; FREE_PRODUCT not in cart → `NO_BENEFIT`; total never < 0; ~10 hand-calculated carts
- `quote_voucherOtherCustomer_200NotFoundReason`, `checkout_voucherNoBenefit_422NothingSaved`
- `checkout_discountVoucher_usedAndSnapshotted`, `cancel_voucherAvailableAgain`, `expiry_voucherPastDate_expired`
- `checkout_voucherUsedMeanwhile_409RolledBack`, `quote_matchesCheckoutTotal_withVoucherCouponAndPromotions`

---

## Rules for every agent

Same as Task 6: follow `CLAUDE.md`; constructor injection; thin controllers; `@Transactional` on writing service
methods; DTO records only; lists paginated (max 100); test names `methodName_condition_expectedResult`;
integration tests extend `IntegrationTest` (tests share one database and don't roll back — create what you need,
and never leave something behind that changes other tests' results). Points are `int`, money is `BigDecimal`
scale 2. No `Co-Authored-By` lines. Don't touch Flyway — ask the lead. Before finishing: `cd backend &&
./mvnw test` passes (also with `-Dsurefire.runOrder=reversealphabetical`); endpoints look right in Swagger.

## Merge order

1. Step 0 → `main`.
2. Agents work in parallel from that `main`.
3. Merge **A → B → C** (B's redeem gets A's FIFO spending; C is independent of both but its end-to-end numbers
   need everything). After each merge, the next branch merges `main` in and re-runs `./mvnw test`.
4. After all three, one end-to-end test on `main`: an admin creates a $5 voucher reward (100 points) and a free
   delivery reward; a customer's $120 order is delivered → 5 points, notified; the admin adds 200 points →
   redeem the $5 voucher (balance 105) → quote with the voucher and a coupon matches checkout → the order is
   cancelled → the voucher is AVAILABLE again → used on a new order that is delivered then refunded → points
   reversed; a free-delivery voucher on a free-delivery order is refused (422); points older than a year expire.

## Done when

- [x] Step 0 merged
- [x] Agent A merged
- [x] Agent B merged
- [x] Agent C merged
- [x] End-to-end test passes (`LoyaltyEndToEndTest`); `CLAUDE.md` "Current phase" → Phase 7 done
