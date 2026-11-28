# Task 8 — Phase 8: Subscriptions (3 agents in parallel)

Customers buy a **Monthly** or **Yearly** plan and pay with **KHQR**. While they are a **member** they get free
city delivery, member points (`point_rules.member_points`) and members-only promotions. Buying again early
**extends** the membership (the new period starts when the current one ends). A reminder goes out 3 days before
the membership ends; ended periods expire automatically.

Already done (on `main`): Phases 1–7 (users, catalog & inventory, audit & notifications, cart / checkout /
orders, KHQR payments, promotions & coupons, points & rewards). Same workflow as `task/task7.md`.

Read first: `CLAUDE.md` (**Pricing order**, "Member"), `PRD.md` §3.10 Subscription, §3.9 (subscriber points),
§3.11 (Subscription expiring) and §7 (assumptions 1 and 2), `architecture.md` §4.2 (Subscription tables,
`payments.payment_type`), §5.2 (payment), §5.5 (pricing: free for active subscribers), §6.3 (subscription expiry
job).

**Not in this phase:** auto-renew (KHQR can't charge a customer without them scanning; the reminder asks them
to renew), card / ABA PayWay payments, upgrading or switching plan mid-period with a price difference (a new
plan simply starts when the current one ends), partial refunds, RabbitMQ `q.subscription` (Phase 9 —
in-process now), Telegram, frontend screens, the AI tool `getMySubscription` (Phase 11).

---

## How the work is split

| | Agent A — Plans & buying | Agent B — Membership lifecycle | Agent C — Member benefits |
|---|---|---|---|
| Branch | `task8/agent-a-plans` | `task8/agent-b-lifecycle` | `task8/agent-c-benefits` |
| Builds | plans admin + public list, buy (PENDING + KHQR), cancel unpaid, unpaid-expiry job, my subscription / history / detail | activation (stacking periods, late payments), expiry job + 3-day reminder, admin list / detail / cancel with refund flag | free city delivery in pricing, members-only promotions (checkout, public list, broadcast), member points end to end, member info on orders |

**Step 0** (lead, on `main`) adds the tables, entities, the payment-module changes and the contracts below, so
no agent waits. Step 0's `SubscriptionActivation.activate` already works for a PENDING period (stacked after
the current one) and `MembershipService.membership` is the real query, so A can test buying end to end and C can test benefits
before B lands.

---

## Permissions (PRD §2.1)

| Feature | ADMIN | MANAGER | STAFF | CUSTOMER |
|---|---|---|---|---|
| Subscription plans (create / edit / deactivate) | ✅ | ❌ | ❌ | ❌ |
| See customers' subscriptions | ✅ | ✅ | ❌ | ❌ |
| Cancel a paid subscription period (flags the payment for refund, audited) | ✅ | ❌ | ❌ | ❌ |
| Plans list (active plans) | public | | | |
| Buy, pay, cancel my unpaid purchase, my subscription / history | — | — | — | ✅ |

---

## Subscription rules

```
plan             name, duration_months (1 or 12), price > 0, description, free_city_delivery, is_active
                 seed: Monthly 1 month $4.99, Yearly 12 months $49.99 (both free city delivery; PRD §7.2)
period           one user_subscriptions row per purchase; snapshots plan_name, duration_months, price_paid,
                 free_city_delivery (editing a plan never changes a bought period)

buy              active plan → PENDING row, expires_at = now + 15 min, KHQR payment (payment_type SUBSCRIPTION,
                 amount = price_paid); one PENDING per customer (409 SUBSCRIPTION_PENDING — pay or cancel it)
unpaid           customer cancels, or 15 min pass (job every minute) → CANCELLED, payment CANCELLED
paid             PaymentProcessor → SubscriptionPaymentSucceededEvent (same transaction) → activate:
                   start_date = max(now, end of the customer's last ACTIVE period)   ← early renewal stacks
                   end_date   = start_date + duration_months (calendar months, UTC; Jan 31 + 1 → Feb 28)
                   status ACTIVE, paid_at; notification SUBSCRIPTION_ACTIVATED
                 a payment that arrives after the row was CANCELLED as unpaid still activates it (nothing was
                   reserved, the customer paid for it) — subscription payments are never LATE
ACTIVE           = paid and not ended; a stacked period is ACTIVE with a future start_date
member at t      ⇔ an ACTIVE period with start_date <= t < end_date   (dates decide, not the job)
                 periods of one customer never overlap (DB exclusion constraint)
expiry           daily 00:05 (Asia/Phnom_Penh): ACTIVE with end_date <= now → EXPIRED
reminder         same job: membership ends within 3 days (the last ACTIVE period's end_date) and no later
                   period → SUBSCRIPTION_EXPIRING once (reminder_sent_at)
admin cancel     only the customer's latest ACTIVE period (current or stacked; otherwise 409, so later periods
                   never need moving) → CANCELLED, cancelled_at / _by, reason; payment refund_required = true
                   → the existing "mark refunded by hand" flow; membership ends now if it was current
```

## Benefit rules

```
free city delivery   member at checkout AND delivery_type CITY AND the current period's free_city_delivery
                     → delivery fee 0 before the order slot (PricingInput.memberFreeDelivery;
                       PricingResult.memberDeliverySaving = the fee that was waived)
                     then: a FREE_DELIVERY promotion gives nothing (another order offer can take the slot);
                       a FREE_DELIVERY coupon → couponStatus NO_BENEFIT (quote explains, checkout 422 COUPON_INVALID);
                       a FREE_DELIVERY voucher → NO_BENEFIT (already handled by the fee-0 rule from Phase 7)
member points        orders.is_member_order = member at checkout (snapshot; ending the membership later doesn't
                     change it) → earnForOrder already uses member_points
members-only promos  automatic: apply to members only; coupon: members only, else "Coupon X is for members only"
                     (already the message); public list shows them with membersOnly = true (so non-members see
                     what they'd get); launch broadcast of a members-only promotion → members only
```

---

## Step 0 — shared contract ✅ done (on `main`)

Already built and tested. Every agent builds on these files and **must not change them**.

**Things to know before you start:**
- **Activation already stacks** (Step 0): a PENDING period starts at max(paidAt, the customer's last ACTIVE
  end), so renewals never hit the no-overlap constraint. B adds `lockAllForUser`, CANCELLED-as-unpaid and the
  event. To activate a CANCELLED row, clear `cancelled_at` (CHECK: only CANCELLED rows have it).
- **Subscription payments are never LATE**: `PaymentProcessor` applies them even when the payment is
  CANCELLED (unpaid expiry) and publishes `SubscriptionPaymentSucceededEvent`; the order path is unchanged.
- **Membership is by dates**: `MembershipService.membership / isMember / memberIds`. An ACTIVE period whose
  `end_date` passed is not a member even before the expiry job runs. `memberUntil` = the last ACTIVE end.
- **`PromotionService.offersFor`** now takes `member`; the old 4-argument overload stays (= not a member) for
  existing tests. Step 0 still skips members-only promotions.
- **`PricingInput`** gains `memberFreeDelivery` (old constructors = false); `PricingResult` gains
  `memberDeliverySaving` (Step 0: always 0) and `CouponStatus.NO_BENEFIT` (never returned yet;
  `couponProblem` has a placeholder message C may improve). `PricedCart.membership()`; checkout sets
  `is_member_order`.
- **`SubscriptionPurchaseService`**: signatures only; Agent A may change them (nobody else calls them).
- **Admin payments** list / detail now have `paymentType` and `subscriptionPublicId`.
- **Shared test state:** `IntegrationTest` resets the two seeded plans (fixed public ids
  `SubscriptionFixtures.MONTHLY` / `YEARLY`) and deactivates every other plan after each test.
- **Fixtures** (`SubscriptionFixtures`): `monthly()`, `yearly()`, `plan(months, price[, freeCityDelivery])`,
  `member(customer[, plan[, start, end]])` (ACTIVE + SUCCESS payment; default started a day ago),
  `period(customer, plan, status, start, end)` (no payment), `pending(customer[, plan])` (real KHQR payment),
  `payment(period)`, `payAtBakong(period)`, `reload(period)`. Times are truncated to microseconds (what
  PostgreSQL keeps).

### 1. `V8__subscriptions.sql`
- `CREATE EXTENSION IF NOT EXISTS btree_gist` (for the exclusion constraint; ships with the pgvector image).
- `subscription_plans`: `id`, `public_id`, `name` UNIQUE, `duration_months` (CHECK IN (1, 12)), `price`
  NUMERIC(12,2) > 0, `description`, `free_city_delivery` BOOLEAN default true, `is_active`, `created_by`,
  timestamps. Seeded with the two plans above.
- `user_subscriptions`: `id`, `public_id`, `user_id` → users, `plan_id` → subscription_plans, snapshots
  `plan_name`, `duration_months`, `price_paid`, `free_city_delivery`; `status`
  (`PENDING`/`ACTIVE`/`EXPIRED`/`CANCELLED`), `expires_at` (PENDING's payment deadline), `start_date` /
  `end_date` TIMESTAMPTZ NULL (set at activation), `paid_at`, `reminder_sent_at`, `cancelled_at`,
  `cancelled_by` → users, `cancel_reason`, `created_at`, `updated_at`.
  CHECKs: ACTIVE / EXPIRED have start and end (`end_date > start_date`); PENDING has neither.
  Partial UNIQUE `(user_id) WHERE status = 'PENDING'`.
  `EXCLUDE USING gist (user_id WITH =, tstzrange(start_date, end_date) WITH &&) WHERE (status = 'ACTIVE')`.
  Indexes `(user_id, status)`, `(status, end_date)`, `(status, expires_at)`.
- `payments`: ADD `user_subscription_id` NULL → user_subscriptions; replace `chk_payments_order` with "exactly
  one": `(payment_type = 'ORDER' AND order_id IS NOT NULL AND user_subscription_id IS NULL) OR (payment_type =
  'SUBSCRIPTION' AND user_subscription_id IS NOT NULL AND order_id IS NULL)`; index `(user_subscription_id)`.

### 2. Entities, enums, repositories (subscription module) and contract changes elsewhere
- `SubscriptionPlan`, `UserSubscription`, `SubscriptionStatus` and their repositories (agents may **add**
  query methods). `UserSubscription.status` is updated only through the services below (no read-only trick
  needed: every change happens under the row lock).
- `UserSubscriptionRepository.lockById(id)`, `lockAllForUser(userId)` (`SELECT … FOR UPDATE` of every row of
  the customer: two activations of one customer run one after the other), `lastActiveEnd(userId)`.
- **Payment module (lead):** `Payment.userSubscriptionId`, `paymentType` mapped;
  `PaymentService.createForSubscription(subscriptionId, reference, amount, expiresAt)` (KHQR, bill number
  `reference` = `SUB-` + 8 characters of the public id), `cancelPendingForSubscription(subscriptionId)`,
  `findForSubscription(subscriptionId)`, `flagRefundForSubscription(subscriptionId)` (SUCCESS → refund_required).
  `PaymentProcessor.confirm`: for SUBSCRIPTION payments locks the subscription first
  (`SubscriptionLookupService.lockForPayment`), then the payment (same order as cancel / expiry), is never LATE,
  and publishes `payment.event.SubscriptionPaymentSucceededEvent(paymentId, subscriptionId, paidAt)` instead of
  `PaymentSucceededEvent`. Simulation (`/api/payments/{id}/simulate`) works for my subscription payments; the
  admin payment list / detail show `paymentType` and `subscriptionPublicId` (order fields null).
- **Order module:** `PricingInput.memberFreeDelivery` (boolean), `PricingResult.memberDeliverySaving`,
  `PricingResult.CouponStatus.NO_BENEFIT` (Step 0 pricing ignores the flag; nothing returns NO_BENEFIT yet).
  `CheckoutQuoteService.price` calls `MembershipService.membership(userId, now)`, keeps it in
  `PricedCart.membership()` and passes `memberFreeDelivery = membership.freeCityDelivery() && CITY`; checkout sets
  `orders.is_member_order = membership.member()`.
- **Promotion module:** `PromotionService.offersFor(userId, lines, couponCode, member, now)` — Step 0 passes the
  flag through and still skips members-only (Agent C makes it count).
- New `ErrorCode`s: `SUBSCRIPTION_PENDING` (409), `PLAN_INACTIVE` (422), `SUBSCRIPTION_NOT_CANCELLABLE` (409).
  `NotificationType.SUBSCRIPTION_ACTIVATED`, `SUBSCRIPTION_EXPIRING`; `AuditEntity.SUBSCRIPTION_PLAN`,
  `SUBSCRIPTION`.

### 3. Contracts
- **Membership (real in Step 0)** — `subscription.service.MembershipService.membership(userId, now)` →
  `Membership(boolean member, String planName, Instant memberUntil, boolean freeCityDelivery)`: `memberUntil` =
  end of the last ACTIVE period of the unbroken chain that covers `now`; not a member → `(false, null, null,
  false)`. `memberIds(Pageable, now)` for the broadcast (Agent C uses it).
- **Activation (Agent B)** — `subscription.service.SubscriptionActivation.activate(subscriptionId, paymentId,
  paidAt)`, `Propagation.MANDATORY` (as built: a per-customer advisory lock, `lockActivationsOf`, instead of
  `lockAllForUser` — confirmation already holds the paid row, so locking all rows would deadlock two payments of
  one customer), called by Step 0's `SubscriptionPaymentListener` (plain `@EventListener`,
  same transaction). Step 0 version: PENDING → ACTIVE, stacked after the last ACTIVE period; B adds
  `lockAllForUser`, CANCELLED-as-unpaid, and the event `SubscriptionActivatedEvent(userId, subscriptionId)`.
- **Buying (Agent A)** — `subscription.service.SubscriptionPurchaseService.buy(userId, planPublicId, now)`,
  `cancelUnpaid(userId, publicId, now)`, `expireUnpaid(subscriptionId, now)` (locks the subscription, then
  `cancelPendingForSubscription`). Step 0: signatures only (throw `UnsupportedOperationException`); fixtures
  create rows directly.
- **Lookup (Step 0)** — `SubscriptionLookupService.lockForPayment(id)` → `SubscriptionSummary(id, publicId,
  userId, status, pricePaid)`, `findMine(userId, publicId)`.

### 4. Test support
- `SubscriptionFixtures` (bean in every `IntegrationTest`): `plan(months, price[, freeCityDelivery])`,
  `member(customer[, plan, start, end])` (an ACTIVE period + its SUCCESS payment), `pending(customer[, plan])`
  (PENDING + KHQR payment), `period(customer, status, start, end)`, `payment(subscription)`, `reload`.
- `IntegrationTest` puts the two seeded plans back after every test (as for point rules). Rows you create stay:
  **use your own customers** — a customer you make a member stays one for every later test.
- `subscription/service/Step0SubscriptionSchemaTest` (constraints: one PENDING, no overlap, exactly-one payment
  link; a confirmed payment activates and stacks; late payment never LATE; refund flag; membership by dates;
  checkout snapshots `is_member_order`; admin payment shows the subscription).

---

## File ownership

| File / area | Owner |
|---|---|
| Step 0 files (migration, entities, enums, repositories' existing methods, contract records and signatures, payment-module changes, `MembershipService`, `SubscriptionLookupService`, `SubscriptionPaymentListener`, the checkout / quote wiring, fixtures) | **lead only** |
| `AdminSubscriptionPlanController` + service; public `SubscriptionPlanController`; body of `SubscriptionPurchaseService`; `SubscriptionController` (buy, cancel, me, history, detail); `UnpaidSubscriptionExpiryJob` | Agent A |
| Body of `SubscriptionActivation`; `SubscriptionExpiryJob` (expire + reminders); `SubscriptionNotificationListener`; `AdminSubscriptionController` (list, detail, cancel) + service | Agent B |
| `memberFreeDelivery` / `NO_BENEFIT` in `PricingCalculator.price` and its tests; quote response's member section; members-only in `PromotionService` / `PublicPromotionService` / `PromotionRepository` (added queries); members-only broadcast in `PromotionNotificationListener`; member fields in order detail responses | Agent C |
| `SecurityConfig`, `common/exception/**`, Flyway, `payment/**` | **lead only** |

---

## Agent A — Plans & buying

### Build
- **Plans** `/api/admin/subscription-plans` (ADMIN): list, create, update, deactivate; name unique (409),
  `duration_months` 1 or 12, price > 0 (scale 2); audit rows. Editing a plan never changes bought periods.
  Public `GET /api/public/subscription-plans` (anonymous requests are only allowed on `/api/public/**`): active plans with price per month (yearly ÷ 12, HALF_UP), never internal ids.
- **Buy** `POST /api/subscriptions` `{planId}` (CUSTOMER): inactive / unknown plan → 422 `PLAN_INACTIVE` / 404;
  one transaction: PENDING row with snapshots, `expires_at = now + 15 min`,
  `PaymentService.createForSubscription`; returns the subscription with its payment (KHQR string, expiry).
  Already PENDING → 409 `SUBSCRIPTION_PENDING` (the partial unique index decides under concurrency).
  Buying while a member is allowed (early renewal; B stacks it).
- **Cancel unpaid** `POST /api/subscriptions/{publicId}/cancel` (own, PENDING only; else 409
  `SUBSCRIPTION_NOT_CANCELLABLE`) → CANCELLED + payment CANCELLED.
- **Mine** `GET /api/subscriptions/me` (membership: member, plan, member until, the pending purchase if any),
  `GET /api/subscriptions` (paginated history, newest first), `GET /api/subscriptions/{publicId}` (with payment
  status; someone else's → 404).
- **`UnpaidSubscriptionExpiryJob`** every minute + `@SchedulerLock`: PENDING past `expires_at` → `expireUnpaid`
  each in its own transaction (a payment confirmed meanwhile wins: the row is no longer PENDING once locked).

### Tests (at least)
- `buy_activePlan_pendingWithKhqrPayment`, `buy_inactivePlan_422`, `buy_twiceConcurrently_onePending409`
- `buy_thenSimulatePay_memberNow` (Step 0 activation), `cancelUnpaid_paymentCancelled`,
  `cancelUnpaid_paid_409`, `unpaidExpiryJob_pastDeadline_cancelled`, `unpaidExpiry_vsPayment_paymentWins`
- `plans_manager_403`, `plans_durationNotOneOrTwelve_422`, `publicPlans_inactiveHidden`,
  `planEdited_boughtPeriodUnchanged`, `subscriptionDetail_otherCustomer_404`

---

## Agent B — Membership lifecycle

### Build
- **`SubscriptionActivation.activate`** exactly as **Subscription rules / paid**: `lockAllForUser`, then
  PENDING or CANCELLED-as-unpaid (no `cancelled_by`) → ACTIVE with stacked dates and `paid_at`; anything else
  (already ACTIVE, admin-cancelled) → log and leave it (the payment processor already treats a second
  confirmation as DUPLICATE). Publishes `SubscriptionActivatedEvent`.
- **`SubscriptionExpiryJob`** daily 00:05 (Asia/Phnom_Penh) + `@SchedulerLock`: expire ended periods; send
  each due reminder once (`reminder_sent_at`), each customer in its own transaction.
- **`SubscriptionNotificationListener`** (AFTER_COMMIT): `SUBSCRIPTION_ACTIVATED` (plan, member until),
  `SUBSCRIPTION_EXPIRING` (ends at, "buy again to keep your benefits").
- **Admin** `GET /api/admin/subscriptions?status=&user=` (ADMIN, MANAGER; paginated), `GET
  /api/admin/subscriptions/{publicId}` (with payment), `GET /api/admin/users/{publicId}/subscription`
  (membership + periods), `POST /api/admin/subscriptions/{publicId}/cancel` `{reason}` (ADMIN, reason required,
  audited) exactly as **admin cancel**.

### Tests (at least)
- `activate_notMember_startsNow`, `activate_earlyRenewal_startsAtCurrentEnd`,
  `activate_yearlyAfterMonthly_stacked`, `activate_jan31Monthly_endsFeb28`
- `activate_lateAfterUnpaidCancel_activated`, `activate_twiceSameSubscription_onlyOnce`
- `activate_twoOfOneCustomerConcurrently_noOverlap`
- `expiryJob_endedOnly_expired`, `membership_endedButJobNotRun_notMember`
- `reminder_threeDaysBefore_onceOnly`, `reminder_stackedPeriodAfter_notSent`
- `adminCancel_latestPeriod_refundFlaggedAndNotMember`, `adminCancel_notLatest_409`,
  `adminCancel_manager_403`, `adminCancel_noReason_422`

---

## Agent C — Member benefits

### Build
- **Pricing**: `memberFreeDelivery` → fee 0 before the order slot, `memberDeliverySaving`; FREE_DELIVERY
  promotion / coupon / voucher behaviour exactly as **Benefit rules**; total ≥ 0. Pure JUnit tests, ArchUnit
  `pricingIsPureLogic` still holds.
- **Quote / checkout**: quote response gains `member: { member, planName, memberUntil, freeDelivery, saving }`;
  `couponProblem` explains `NO_BENEFIT` ("delivery on this order is already free for members"); checkout 422s it.
- **Members-only promotions**: `offersFor(..., member, ...)` includes members-only automatic promotions and
  coupons for members; public `GET /api/promotions` shows them with `membersOnly: true`; a members-only
  promotion's broadcast goes to `MembershipService.memberIds` only (in batches, as today).
- **Orders**: customer and admin order detail show `memberOrder` and, when the fee was waived, "free member
  delivery" (from `is_member_order` + CITY + fee 0; nothing new stored).

### Tests (at least)
- pricing: member CITY → fee 0 and saving; member + FREE_DELIVERY promotion → another order offer wins;
  member + FREE_DELIVERY coupon → `NO_BENEFIT`; member + FREE_DELIVERY voucher → `NO_BENEFIT`; PROVINCE member
  pays the company fee; ~6 hand-calculated carts
- `checkout_memberCity_freeDeliveryAndMemberOrder`, `checkout_memberProvince_feeCharged`,
  `checkout_planWithoutFreeDelivery_feeCharged`
- `deliver_memberOrder_memberPoints` ($60 → 2 points), `deliver_membershipEndedAfterCheckout_stillMemberPoints`
- `offers_membersOnlyAutomatic_memberOnly`, `checkout_membersOnlyCoupon_nonMember422`,
  `publicPromotions_membersOnlyFlagged`, `broadcast_membersOnly_onlyMembersNotified`
- `quote_matchesCheckoutTotal_memberWithCouponAndVoucher`

---

## Rules for every agent

Same as Task 7: follow `CLAUDE.md`; constructor injection; thin controllers; `@Transactional` on writing service
methods; DTO records only; lists paginated (max 100); test names `methodName_condition_expectedResult`;
integration tests extend `IntegrationTest` (tests share one database and don't roll back — create what you need,
and never leave something behind that changes other tests' results; a member customer is a member forever in
the shared DB, so never make a shared / seeded customer one). Money is `BigDecimal` scale 2; dates `Instant`
from the injected `Clock`. Cross-module calls pass enum names as strings (ArchUnit). No `Co-Authored-By` lines.
Don't touch Flyway or `payment/**` — ask the lead. Before finishing: `cd backend && ./mvnw test` passes (also
with `-Dsurefire.runOrder=reversealphabetical`); endpoints look right in Swagger.

## Merge order

1. Step 0 → `main`.
2. Agents work in parallel from that `main`.
3. Merge **A → B → C** (B's late-payment and stacking tests are nicer with A's buy endpoint; C is independent
   but its end-to-end numbers need everything). After each merge, the next branch merges `main` in and re-runs
   `./mvnw test`.
4. After all three, one end-to-end test on `main`: an admin edits the Monthly plan price; a customer buys
   Monthly → pays by simulation → member, notified; a CITY order of $60 is free-delivery, sees a members-only
   promotion, is delivered → 2 points; buys Yearly early → starts at the Monthly end (13 months); a second buy
   while one is unpaid → 409; an unpaid purchase expires after 15 min and its late payment still activates it;
   3 days before the end → one reminder; after the end the job expires the periods and the next CITY order pays
   the fee and earns 1 point; an admin cancels the latest period → refund flagged, membership shortened.

## Done when

- [x] Step 0 merged
- [x] Agent A merged
- [x] Agent B merged
- [x] Agent C merged
- [x] End-to-end test passes (`SubscriptionEndToEndTest`); `CLAUDE.md` "Current phase" → Phase 8 done
