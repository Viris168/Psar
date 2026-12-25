# Task 9 — Phase 9: RabbitMQ, transactional outbox & background jobs (3 agents in parallel)

A customer can place an order while RabbitMQ is down. The order and the work it creates commit together in
PostgreSQL. When RabbitMQ comes back, staff get one notification, even if a worker crashes and the message
is delivered twice. A failed message can be inspected and replayed without charging, awarding or notifying twice.

**M4 integration on local main.** The three branches were merged in order from Step 0 (`094737f`).
M1 is `e676945`, M2 is `42e737d` and M3 is `f3559fb`. Integration commit `f043455` adds
the broker-backed walkthrough. The [rollout flags](../README.md#phase-9-messaging) default to false.
See [broker recovery](task9-messaging-operations.md) and [job settings](task9-jobs.md).

Read first: `CLAUDE.md` (Events and background work, Modules, Testing), `PRD.md` §3.11, reliability requirements
and week 20, `architecture.md` §5–6, `task/task5.md` (payment confirmation), `task/task7.md` (points) and
`task/task8.md` (membership). Check the current code before using an example from the architecture.

**Not in this phase:** card payments, email, dashboard screens, AI document processing, a public queue or
replay API, automatic refunds or changes to checkout prices. No storefront API changes required.

---

## Milestone plan

Target: the PRD's **week 20** event-driven milestone. These are acceptance gates, not estimates of days.

| Milestone | Owner | Exit check |
|---|---|---|
| M0 — Shared contract | Lead | V13 migrates fresh and existing databases. One committed transaction produces a pending event, a rollback produces none. Existing behaviour still works. |
| M1 — Reliable delivery | A | A real RabbitMQ test proves outage recovery, confirmed publishing, duplicate delivery, three retries, dead-lettering and replay. |
| M2 — Notifications | B | Order, payment, stock, points, membership and promotion notifications survive restarts and reach the intended recipients once. |
| M3 — Jobs and Telegram | C | Scheduled work survives two schedulers and worker restarts. Reminders and the admin summary pass clock-controlled tests. |
| M4 — Cutover and demo | Lead + A/B/C | Switch each migrated flow once, run the outage walkthrough and regression suites, document operations and update the phase tracker. |

M1–M3 start in parallel after M0. Integrate **A → B → C**. M4 requires all three.

## How the work is split

| | Agent A — Messaging | Agent B — Consumers | Agent C — Jobs & Telegram |
|---|---|---|---|
| Branch | `task9/agent-a-messaging` | `task9/agent-b-consumers` | `task9/agent-c-jobs` |
| Builds | RabbitMQ topology, relay, confirms, retry, dead letters, replay | event mapping, notification handlers, recipient deduplication, promotion batches | job dispatch and workers, missing schedules, Telegram adapter, daily summary |
| Can test before other branches land | publish fixture events to a test queue | call handlers twice with the same envelope | capture events with the Step 0 fixtures and use a fake Telegram sender |

---

## Permissions and recipients (PRD §2.1, §3.11)

| Event | Recipient / access |
|---|---|
| Order ready for processing, overdue delivery | Staff according to existing order visibility |
| Status, tracking, unpaid cancellation, points, subscription, cart reminder | Affected customer only |
| Low stock | Managers, preserving existing admin visibility |
| Promotion launched | Eligible active customers, members only for a members-only offer |
| Daily summary | Active admins only |
| Queue inspection and replay | Broker operators with restricted credentials, no storefront access |

Keep notifications behind existing ownership checks. Resolve recipients at consumption through module services.
Never log tokens, QR strings, addresses, phone numbers or Telegram chat IDs. Use isolated test credentials.

## Event and transaction rules

```
business transaction   write business rows + PENDING outbox row, then commit together
relay                   every 5 seconds claim due rows → publish persistent messages → confirm + routed → SENT
consumer                begin → claim (consumer, event ID) → reload and apply → commit → acknowledge
redelivery              already committed claim → acknowledge without applying again
failure                 roll back claim and effect → retry 3 times with backoff → dead-letter
replay                  correct cause → republish original envelope and event ID → verify result
```

- Delivery is **at least once**. A crash between broker confirmation and marking SENT can produce a duplicate.
  A crash after a consumer commits but before acknowledgement must also be harmless.
- Keep authentication, shopping, checkout, inventory reservation, admin writes and payment verification rules
  intact. Never accept a queue message as proof of payment. Only the existing verified confirmation path can
  mark a real payment successful. Keep order payment and subscription activation atomic with confirmation.
- **Transaction boundaries in architecture §5–6** use queued work to request payment checks and to notify
  after delivery. Keep points earned in the DELIVERED transaction, as in Phase 7. Do not add a second
  `q.points.award` writer or a second payment confirmation path.
- Preserve the order late-payment refund flag, late subscription activation, member points snapshot, COD and
  manual driver assignment. A Bakong outage remains unverified. Keep the configured call budget and late window.
- Keep synchronous Spring listeners that enforce business invariants. Replace only the asynchronous side effects
  selected for migration. File deletion and other unrelated infrastructure events stay on their current path.
- Use IDs in domain payloads. A delayed status message must refer to its own history row, not infer the old
  transition from the order's current status. If a fact cannot be reloaded, persist it in the owning module first.

---

## Step 0 — shared contract (lead, local main)

Complete before branching. The lead owns changes shared by two or more agents. Keep the existing application
usable while consumers are being built. No production publisher should target a queue without a working handler.

### 1. `V13__messaging.sql`

V9 already created wishlists and V12 added delivery-company public IDs. Check the next free version again
before merging. Never edit an applied migration or recreate `shedlock`.

- `outbox_events`: UUID primary key, aggregate type and ID, event type (routing key), schema version, JSONB
  payload, status PENDING / SENT / FAILED, attempts, created_at, next_attempt_at, claim token and lease expiry,
  sent_at, bounded sanitised last_error. Index pending rows by due time and creation time. Reclaim expired leases.
- `processed_messages`: primary key (consumer_name, event_id), processed_at. Insert with ON CONFLICT DO NOTHING
  **inside the same transaction** as the handler's writes. A failed attempt must leave no committed claim.
- Add unique business keys for scheduled occurrences and notification deliveries. A repeat scan can produce a
  different event ID for the same work. Include recipient and channel for fan-out. Persist promotion batch
  progress and Telegram delivery state. Keep deduplication records through the supported replay period.
- Check notification type constraints, cart activity timestamps and order history fields. Agree on any missing
  columns, indexes and enum values with B/C now. Test upgrade from V12 with existing orders and notifications.

### 2. Contracts

- Enable `spring-boot-starter-amqp` in `backend/pom.xml`. Configure broker connection from environment variables
  for local and Compose profiles. Keep credentials out of Git. Use the existing scheduling configuration.
- Reuse `messaging/event/DomainEvent.routingKey()`. Define a versioned envelope with event ID, routing key,
  aggregate type and ID, occurrence time and ID-only payload. Use an explicit allowlist of schemas. No arbitrary
  Java class deserialization. Reject unknown versions without executing a handler.
- Provide a working `OutboxPublisher.publish` requiring an existing transaction, a shared transactional
  `processOnce(consumerName, eventId, handler)`, routing constants and typed ID records. Define the job occurrence
  key (job, target, scheduled occurrence or business version) and a unique delivery key per logical notification.
- B owns notification creation. C owns dispatch to Telegram. Agree on a notification delivery request carrying
  a persisted delivery ID. B and C can both use the same service without calling another module's repository.
- Inventory current publishers and listeners, including plain Spring records that do not implement `DomainEvent`.
  For each flow write down the producer transaction, durable ID, routing key, consumer and old listener to retire.
  Agree on the overdue thresholds for CITY and PROVINCE, the admin summary metrics and Telegram recipients
  before C implements them. These details are not specified in the PRD.

### 3. Routing contract

Use the durable topic exchange `shop.events`, dead-letter exchange `shop.dlx` and `q.dead-letter`.
The following is the proposed binding list. Each queue receives only work it handles.

| Routing keys | Queue | Handler |
|---|---|---|
| `order.created`, `order.paid`, `order.status.changed`, `order.tracking.updated`, `order.expired`, `payment.late` | `q.notification` | B — preserve staff, customer, tracking and refund alerts |
| `points.earned`, `stock.low`, `subscription.activated`, `subscription.expiring` | `q.notification` | B — targeted in-app notifications |
| `promotion.launched`, `promotion.batch` | `q.promotion.broadcast` | B — eligible customer batches |
| `payment.check.requested` | `q.payment.process` | C + lead — run the existing gateway check by payment ID |
| `subscription.expiry.requested`, `subscription.unpaid.requested` | `q.subscription` | C — expiry and reminder work |
| `order.expiry.requested`, `promotion.scan.requested`, `loyalty.expiry.requested`, `token.cleanup.requested` | `q.maintenance` | C — bounded work through existing services |
| `stock.scan.requested`, `delivery.scan.requested`, `cart.scan.requested`, `summary.requested` | `q.reminder` | C — recheck eligibility and create alerts via B's service |
| `telegram.send.requested` | `q.telegram` | C — optional external delivery |

Use a separate binding for driver assignment only if that P1 feature is included. Preserve manual assignment.
Defer `q.ai.document` to Phase 11. Test that every published key has an intended binding.

### 4. Test support

- Extend the project's PostgreSQL Testcontainers support with a RabbitMQ container and isolated test queues.
  Provide a fixed or adjustable Clock, event capture, a duplicate-delivery fixture and a fake Telegram sender.
- Make background scheduling deterministic in tests. Use bounded waits for asynchronous results. Avoid fixed
  sleeps and never purge shared development queues. Keep shared integration test state isolated by unique IDs.
- Prove commit, rollback, duplicate claims, independent consumers and retry after rollback before branching.
  Preserve existing tests until their corresponding flow switches to asynchronous handling.

---

## Step 0 handoff

Step 0 introduced the shared schema and contracts. The merged implementation adds the relay,
bindings, consumers and job workers. Enable them together on an isolated stack before rollout.
Payment authority stays with the existing verification path.

### Using the contracts

- In the owning write transaction call `publisher.publish(new DomainEvent(Route.ORDER_CREATED, new DomainEvent.Order(orderId)))`.
  `OutboxPublisher` requires an active transaction. It returns the saved `EventEnvelope`. No broker connection
  is needed. The relay must reuse the original UUID, schema version, timestamp and payload on every attempt.
- Wire version 1 stores a single reference `{"id": 42}` and the corresponding aggregate type, e.g. `Order`.
  `Route` fixes the payload type for each key. Deserialize into `EventEnvelope`, verify the broker routing
  key matches the envelope, then call `envelope.event(objectMapper)`. Reject unknown schemas and malformed IDs.
- Use `MessageProcessor.processOnce(logicalConsumer, eventId, handler)` with a stable consumer name across replicas.
  False means already handled. Throw failures out of the handler. Acknowledge only after transaction commit.
- `JobDispatcher.enqueue(route, targetId, occurrenceKey, scheduledAt)` inserts a job occurrence and event atomically.
  Target 0 denotes a global scan. Use the scheduled business date or target version as the key. While a target is
  pending, reuse that occurrence. C owns completion and stale-work checks. Each worker receives a JobOccurrence
  ID and resolves the target from that row. Job names use the full routing key.
- B claims APP deliveries by logical key, user and channel. For opted-in recipients call
  `NotificationDeliveryService.requestTelegram(notificationId, deliveryKey)` after the APP insert is flushed,
  before commit. C implements `TelegramSender.send(deliveryId)`. No bot credentials are needed for Step 0.
- Use `MessagingFixtures.capture`, `deliverTwice`, `FakeTelegramSender` and the existing adjustable `TestClock`.
  Import `RabbitTestConfiguration` only in broker tests. The container supplies its own random port and credentials.
  Local dev uses `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USERNAME` and `RABBITMQ_PASSWORD`.
  Compose connects to rabbitmq:5672. Set `RABBITMQ_HEALTH_ENABLED=true` to include the broker in aggregate health.

### Producer inventory for cutover

Each row maps a producer transaction to its queue consumer. The notification flag disables the corresponding
legacy AFTER_COMMIT handler. The synchronous listeners that enforce business invariants remain active.

| Producer | Key and reference | Consumer replacing existing handler |
|---|---|---|
| CheckoutService | order.created → Order | q.notification replaces OrderNotificationListener.onOrderPlaced for COD |
| PaymentProcessor after verified order payment | order.paid → Order | q.notification replaces PaymentNotificationListener.onPaymentSucceeded |
| PaymentProcessor late order payment | payment.late → Payment | q.notification replaces PaymentNotificationListener.onLatePayment |
| OrderWorkflow after saving history | order.status.changed or order.expired → History | q.notification replaces OrderNotificationListener.onStatusChanged. Emit one for expiry. |
| AdminOrderService.setTrackingNo | order.tracking.updated → Order | q.notification, new. Link to the current tracking details, skip removed tracking. |
| PointsLedger | points.earned → PointsEntry | q.notification replaces PointsNotificationListener.onPointsEarned |
| StockService | stock.low → Product | q.notification replaces LowStockNotificationListener.onStockLow |
| SubscriptionActivation / SubscriptionExpiryService | subscription.activated / subscription.expiring → Subscription | q.notification replaces SubscriptionNotificationListener.onActivated / onExpiring |
| AdminPromotionService | promotion.launched / promotion.batch → Broadcast | q.promotion.broadcast replaces PromotionNotificationListener.onBroadcast. Lock the cursor and commit the next event with the page. |

Use order_status_history.id for History. Its status, note and timestamp survive later changes. A tracking change
is a separate request for the current tracking link. Use point_transactions.id for PointsEntry. Keep storage
deletion on its existing Spring listener. Never use an aggregate ID as the message UUID.

### Scheduling decisions for C

- Cart item edits do not reliably update the parent. V13 starts existing carts at migration time. A successful
  add, quantity change or removal refreshes last_activity_at. Skip empty carts and key reminders by cart and
  last activity. Never send based only on a stale scan result.
- Defaults when queued jobs are enabled: CITY overdue 24 hours after OUT_FOR_DELIVERY,
  PROVINCE 72 hours after HANDED_TO_COURIER. Use history timestamps and configurable thresholds. Count placed,
  delivered and cancelled orders for the 24 hours ending at 21:00 Phnom Penh time. Report completed order
  totals by currency. Limit initial Telegram delivery to opted-in admins with verified mappings for that summary.
- At release, recheck the reporting window, recipients and overdue thresholds with the shop. Telegram requires separate opt-in.

---

## File ownership

| Files / changes | Owner |
|---|---|
| Flyway, shared records and interfaces, build and environment config, integration fixtures, payment module, cutover switches | Lead |
| `messaging/config/**`, relay and claim queries in `messaging/outbox/**`, listener infrastructure, broker tests and replay runbook | A |
| Notification handlers and services, event mapping and asynchronous notification tests, promotion fan-out | B |
| Scheduler and worker classes, due-work queries, Telegram delivery, daily summary, clock-based tests | C |
| Shared order, promotion, stock and subscription write sites | Lead wires agreed calls with B/C. C owns scheduler classes, B owns notification handlers. |

## Agent A — Messaging

### Build
- Declare durable queues and exchanges, including quorum queues for payment work. Enable publisher confirms
  and mandatory returns. A positive confirm alone does not establish that a queue accepted the routing key.
- Run the relay every 5 seconds under ShedLock. Claim a bounded batch with row locking and SKIP LOCKED.
  Commit the claim before broker I/O. Update only rows still owned by that claim token. Recover after a crash.
- On nack, return, timeout or disconnect, retain the event and back off. Alert on exhausted attempts and
  keep FAILED rows replayable. Document how a prolonged outage is recovered and how to detect a growing backlog.
- Configure three retries after the initial consumer attempt, then reject without requeue to the DLX. Preserve
  original routing and event IDs. Document targeted replay, verification and when to stop replaying.
- Expose counts and age of pending rows, failed rows, relay errors, queue depth and dead letters through
  existing operational tools. Keep management access private.

### Tests (at least)
- `relay_rolledBackTransaction_nothingPublished`, `relay_brokerDown_pendingThenSent`
- `relay_unroutable_neverSent`, `relay_confirmTimeout_retriesSameId`, `relay_workerDies_leaseRecovered`
- `consume_duplicate_oneEffect`, `consume_twoQueues_bothRun`, `consume_failure_rollsBackClaim`
- `consume_poisonMessage_fourAttemptsThenDeadLetter`, `replay_sameId_noDuplicateEffect`

---

## Agent B — Notification consumers

### Build
- Replace AFTER_COMMIT delivery for migrated flows with transactional outbox writes. Do not serialize entire
  existing event records. Reload history, ledger entries and payment state by ID. Remove the old listener at
  cutover so the same action cannot notify twice.
- Move database effects into the consumer transaction. Existing listeners that catch and log failures or use
  REQUIRES_NEW must be adapted so failed delivery rolls back the claim and reaches the retry policy.
- Preserve existing messages, links, locales, unread counts, access rules, COD handling and late-payment alerts.
  Avoid sending two alerts when both a status transition and an expiry event represent one cancellation.
- Split promotion broadcasts into bounded pages using a stable cursor. Commit each page's deliveries and the
  next work item together. Resume safely after restart. Check active customers and `MembershipService.memberIds`
  for members-only offers. Skip expired or withdrawn offers and deduplicate by campaign and recipient.
- In-app delivery must work with Telegram disabled. Persist optional Telegram work in the same transaction
  as the notification. Never call Telegram from the checkout or notification database transaction.

### Tests (at least)
- `orderPaid_redelivered_staffNotifiedOnce`, `orderExpired_oneCustomerAlert`, `codPlaced_staffNotified`
- `statusChanged_twiceBeforeConsumption_correctHistory`, `trackingAdded_ownerOnly`, `paymentLate_staffAlert`
- `pointsEarned_duplicate_oneNotification`, `subscriptionActivated_ownerOnly`, `stockLow_sameDay_once`
- `broadcast_membersOnly_nonMembersSkipped`, `broadcast_restartMidBatch_noGapsOrDuplicates`
- `notification_writeFails_claimRolledBack`, `telegram_disabled_inAppStillWorks`

---

## Agent C — Jobs and Telegram

### Build

Use the injected Clock and `Asia/Phnom_Penh` for business days. Each scheduler uses ShedLock and enqueues
bounded work in a transaction. Consumers re-read state and skip stale work. Never run the old direct job and
its replacement together. Retain existing locking and transaction boundaries in the services doing the work.

| Job | Schedule | Behaviour |
|---|---|---|
| PaymentCheckJob | Every minute at second 30 | Respect minimum age, per-payment interval, daily budget and late window. Recheck eligibility before calling Bakong. |
| OrderExpiryJob / UnpaidSubscriptionExpiryJob | Every minute | Recheck payment under lock. Release order stock once. Preserve subscription late activation. |
| PromotionLaunchJob | Every 10 minutes | Launch once and enqueue B's broadcast. Preserve date-based eligibility. |
| SubscriptionExpiryJob | Daily 00:05 | Expire ended periods and remind once 3 days before the last active period ends. |
| PointsExpiryJob / VoucherExpiryJob | Daily 00:10 | Preserve ledger and voucher invariants. |
| Low stock | Hourly | Reconcile with event-driven alerts using the same product/day/recipient key. |
| Delivery overdue | Hourly | Check agreed delivery thresholds. Skip delivered or cancelled orders. Alert staff once per overdue incident. |
| Abandoned cart | Hourly | One reminder after 24 hours without changes. Recheck contents, checkout and latest item change. Reset on new activity. |
| Refresh token cleanup | Daily 03:00 | Delete expired records in batches. Preserve valid sessions and any required revocation history. |
| Admin summary | Daily 21:00 | Send one dated summary per admin for the agreed reporting window. |

- Reuse existing jobs and business services. For missed schedules scan outstanding work, persist progress and
  prevent duplicate requests while a target is still queued. Test a delayed worker after a broker outage.
- Serialize or coordinate gateway checks across workers so adding replicas cannot multiply the Bakong budget.
  Never hold a database lock during a network request. A 503 must not mark a payment paid or trigger a burst
  of broker retries. Use the configured payment check schedule for transient verification failures.
- Telegram is P1. Default it off, configure credentials outside Git, use verified recipient mappings and skip
  missing destinations. Keep the daily summary in-app when disabled. Use a fake adapter for tests and demos.
  Track ambiguous send timeouts for reconciliation. Local deduplication cannot guarantee exactly-once remote
  delivery if the provider accepted a request before a worker crashed.

### Tests (at least)
- `schedule_twoInstances_oneOccurrence`, `worker_staleTarget_noChange`, `worker_restart_catchesUp`
- `paymentCheck_503_staysUnverified`, `paymentCheck_duplicate_budgetRespected`, `expiry_paidMeanwhile_skipped`
- `lowStock_scanAndEvent_oneAlert`, `overdue_deliveredBeforeHandling_skipped`
- `cart_idle24Hours_oneReminder`, `cart_editedOrCheckedOut_noStaleReminder`, `cleanup_validSessionPreserved`
- `summary_localDay_adminOnly`, `telegram_disabled_noNetwork`, `telegram_timeout_noBlindResend`
- Re-run all seven existing job suites, including the renewal, late payment and duplicate processing cases.

---

## Rules for every agent

Follow `CLAUDE.md`. Constructor injection, transactional writing services, DTO records, injected Clock, money
as BigDecimal scale 2. Cross modules through services or events only. No new dependencies or shared migrations
outside Step 0 without coordinating with the lead. No `Co-Authored-By` lines.

Integration tests extend `IntegrationTest`. Use isolated fixtures and fake external providers. Never send real
payments or customer messages during tests. Preserve ArchUnit boundaries. Before merging run both orders:

```bash
cd backend
./mvnw test
./mvnw test -Dsurefire.runOrder=reversealphabetical
```

## Merge order

1. Lead completes Step 0 on `main`. Publish the event inventory, schema, branch ownership and fixtures.
2. A, B and C branch from the same commit. Keep incomplete routes disabled.
3. Merge **A → B → C**. Each next branch takes the updated `main` and reruns both test orders.
4. Lead verifies bindings before enabling producers. Drain old work and ensure one path owns each side effect.
   Document rollback with pending rows preserved. Never enable old and new delivery simultaneously.
5. Run `MessagingEndToEndTest` and the walkthrough below on the integrated branch.

## End-to-end walkthrough

1. On an isolated stack, stop RabbitMQ. Place an order and verify stock and PENDING outbox rows. Force a
   second checkout to roll back and verify no event for it. Restart RabbitMQ and observe the backlog drain.
2. Confirm KHQR through the test gateway. Check one PAID transition and one staff alert. Change status twice,
   deliver, and redeliver the same message. Check history, one points award and the customer's notifications.
3. Restart a worker mid-promotion. Verify each eligible member gets one notification and non-members get none.
4. Force a handler failure. Observe the initial attempt plus three retries and one dead letter in RabbitMQ
   management. Fix the fixture, replay twice and verify exactly one database effect.
5. Advance the test clock through expiry and reminder boundaries. Verify stock release, membership, token
   cleanup, cart reminder and admin summary. Confirm a simulated Telegram failure leaves in-app delivery intact.
6. Smoke-test the existing storefront, checkout, membership and staff orders. Run `cd frontend && npm test`.

## M4 verification

At `f043455`, 901 backend tests passed in both normal and reverse order. The storefront regression
run passed 81 tests and the production build succeeded.

- `MessagingEndToEndTest` uses PostgreSQL and RabbitMQ containers with all three flags enabled.
  It checks rollback, checkout during a broker outage, delivery after recovery, fake KHQR confirmation,
  receipt replay, order fulfilment, points, unpaid expiry, stock release and promotion listener restart.
- `OutboxRelayTest` checks retries, dead letters and replay. `QueuedJobTest` covers time-based work and a
  simulated Telegram timeout. The storefront suite covers checkout, membership and staff order handling.
- Real payment and Telegram traffic stay outside this test plan. Before a multi-replica rollout, verify
  scheduler failover on the deployment stack. The local suite uses one application instance per context.

## Done when

- [x] M0 — Shared contract, event inventory and migration upgrade tests implemented and verified locally.
- [x] Commit the reviewed M0 changes on main before branching.
- [x] M1 — A merged. Broker outage, confirms, duplicate delivery, retry, DLQ and replay proven.
- [x] M2 — B merged. Recipient, ordering and broadcast tests pass. Migrated AFTER_COMMIT paths disabled in queue mode.
- [x] M3 — C merged. Scheduled jobs, recovery and Telegram tests pass. Document any deferred P1 scope.
- [x] M4 — End-to-end walkthrough and both backend test orders pass. Frontend regression tests pass.
- [x] Operations guide covers configuration, queue inspection, monitoring, replay and rollback.
- [x] Update `architecture.md` and `CLAUDE.md` Current phase to Phase 9 done, next Phase 10 (Dashboard).
