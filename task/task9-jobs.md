# Phase 9 M3 — queued jobs

The legacy schedules run by default. Enable the broker topology, relay and notification consumers on the
integrated branch before switching all application replicas to queued jobs. Avoid mixed scheduler versions
during cutover. Pause scheduling and drain outstanding job messages before switching back.

## Settings

- `app.messaging.enabled=true` and `app.messaging.jobs-enabled=true` select the queued path. Configure both
  in Spring configuration or use `APP_MESSAGING_ENABLED` and `APP_MESSAGING_JOBSENABLED`.
- Enable the notification migration with `app.messaging.notifications-enabled=true` for event-driven
  low-stock and scheduled alerts to share one recipient claim. Keep all external sends off in tests.
- `app.jobs.city-overdue` defaults to PT24H from OUT_FOR_DELIVERY. `app.jobs.province-overdue` defaults
  to PT72H from HANDED_TO_COURIER. Confirm the shop's service windows before rollout.
- `app.telegram.enabled` defaults to false. Set `APP_TELEGRAM_BOTTOKEN` from a secret store and configure
  `app.telegram.verified-chats` as an explicitly verified map from internal admin user IDs to private chat
  IDs. Use positive numeric chat IDs. A profile entry alone cannot authorize a send. The worker checks
  active admin status, profile equality and the allowlist immediately before claiming the delivery.
  Only daily summaries are supported. No customer or order details go to Telegram.
- Telegram never runs inside the in-app notification transaction. A missing mapping or disabled channel
  leaves the in-app summary available.

## Scheduling

ShedLock protects two scans each minute, at second 0 for maintenance and second 30 for payments.
Promotion work uses ten-minute slots. Cart, delivery and stock scans use hourly slots. Other schedules
use the latest due Phnom Penh business slot. Rescans continue interrupted pages (100 targets per scan
per route) and exclude unfinished work. One bounded batch of up to 30 missed summary slots is queued
each minute until the backlog drains. On first enablement only the latest due summary is sent.

`job_occurrences` stores the business key and target. The target for subscription expiry and points is
the customer. A zero loyalty target means the existing atomic voucher expiry sweep. Unpaid subscriptions,
orders, promotions, carts, stock, delivery and payments use their own IDs. Expired session cleanup is grouped
by user. The daily summary covers the 24 hours ending at 21:00 local time. It reports counts of created,
delivered and cancelled orders, and the USD gross delivered total, before any later refunds.

A payment check reads the current eligibility rules and commits a unique `bakong.budget` slot before the
provider call. Each slot uses the occurrence ID and local date. A short PostgreSQL advisory lock serializes
the daily limit check across workers. No lock spans the network request. A failed or interrupted call
consumes a slot conservatively. The provider's configured interval and late window still apply. A 503 leaves
the payment unverified and the next scheduled check tries again. Never replay a paid transaction as proof of
payment. A change from direct to queued checks mid-day needs to account for calls already made by older nodes.

## Operations

Inspect unfinished occurrences alongside the outbox and RabbitMQ dead-letter queue. Repair and replay
the original event ID when appropriate. Avoid issuing replacement occurrences for a pending target.

```sql
select job_name, count(*) as pending, min(scheduled_at) as oldest
from job_occurrences where completed_at is null group by job_name;

select id, status, attempts, updated_at from notification_deliveries
where channel = 'TELEGRAM' and status in ('SENDING', 'FAILED', 'UNKNOWN')
order by updated_at;
```

A Telegram response timeout records UNKNOWN. A crash after claiming a send can leave SENDING. Check the
recipient's actual delivery before taking any manual action. Replaying those rows cannot send a second
message. Preserve occurrence and claim history through the replay window.

## Verification

Run `./mvnw test -Dtest='*JobTest,MessagingEndToEndTest'` in backend. The opt-in tests use isolated
PostgreSQL and RabbitMQ containers with manual listener invocation, fake Bakong and a mocked Telegram
transport. MessagingEndToEndTest also exercises real broker delivery and listener restart.
Check scheduler failover across replicas before deploying multiple instances.
