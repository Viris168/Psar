# Phase 9 messaging operations

## Startup and rollout

Messaging is off by default. Set `APP_MESSAGING_ENABLED=true` on the backend to enable the topology,
listener retries and relay. Keep business producers off until the relevant consumers are installed. Compose passes
`APP_MESSAGING_ENABLED`, `APP_MESSAGING_NOTIFICATIONSENABLED` and `APP_MESSAGING_JOBSENABLED`
to the backend. They default to false. Supply `RABBITMQ_HOST`, `RABBITMQ_PORT`,
`RABBITMQ_USERNAME` and `RABBITMQ_PASSWORD` via the deployment environment. Keep management access on a
private network with separate operator credentials. Enable `RABBITMQ_HEALTH_ENABLED=true` only if the
broker should affect aggregate health.

1. Migrate through V13 and verify the application account can declare exchanges, queues and bindings.
2. Start with consumers and the relay enabled on a test stack. Inspect the management UI for durable
   topic exchanges `shop.events` and `shop.dlx`, seven quorum work queues, and `q.dead-letter`.
   See [the route map](task9.md#3-routing-contract). The dead-letter binding uses `#` to retain the original key.
3. Verify correlated publisher confirms, mandatory returns, and a successful canary for each consumer.
   Broker confirmation means queued, not consumed. Check the consumer claim and business effect too.
4. Enable each producer only when its replacement consumer works. Disable the old delivery path in the same
   rollout. Do not run the old direct job and the new queued worker for the same targets.

## Observe the backlog

Use a read-only database connection. Inspect the ready, unacknowledged and consumer counts in RabbitMQ
management. The CLI equivalent inside the broker is `rabbitmqctl list_queues name type messages_ready messages_unacknowledged consumers`.
Check the DLQ after a deployment, on any alert and before replay. The backend increments the Micrometer
counter `psar.outbox.publish.errors` on deferred or failed publishes. Use an internal registry or the
application logs. No new public Actuator endpoints are required.

```sql
SELECT status, count(*) AS rows, min(created_at) AS oldest,
       now() - min(created_at) AS oldest_age,
       count(*) FILTER (WHERE lease_until <= now()) AS expired_leases
FROM outbox_events WHERE status IN ('PENDING', 'FAILED') GROUP BY status;

SELECT id, event_type, status, attempts, next_attempt_at, lease_until, last_error
FROM outbox_events WHERE status IN ('PENDING', 'FAILED')
ORDER BY created_at, id LIMIT 50;
```

Investigate any FAILED row or DLQ arrival. A rising oldest age over several relay cycles with no progress
can mean broker downtime, an inactive scheduler, absent consumers, a missing binding or insufficient
capacity. Check for a live ShedLock owner, queue alarms, broker connectivity, routability and consumer
errors before intervening. Do not expose payloads or credentials in incident notes.

## Outage and recovery

Every five seconds after the previous run, the relay takes at most 20 claims, one at a time. Each one-minute
lease commits before broker I/O. A dead worker's claim becomes eligible automatically. A negative ack,
return, connection failure or missing confirm after five seconds defers the row and ends the current run.
Delays start at five seconds and double up to 15 minutes. After 12 unsuccessful attempts the row is FAILED.
Restore service first and watch pending rows drain before reactivating failed rows. A lost confirmation can
produce the same UUID twice. Keep processed_messages and business deduplication keys intact.

Consumer exceptions roll back their transactional claim and effects. Three retries follow the initial
attempt with delays of 1, 2 and 4 seconds. Exhausted delivery is rejected without requeue. Quorum queues
forward it to the DLX with at-least-once delivery. If the DLQ is unavailable, repair the binding or queue
before retrying application work.

## Targeted replay

1. Identify the source UUID from messageId and confirm it matches the envelope and outbox row. Inspect the
   original routing key and the DLQ death history. For a FAILED publisher row there may be no DLQ entry.
   Check the intended consumer's claim, current business state and any external provider receipt. Stop for
   manual reconciliation if an external send or payment is ambiguous. Never manufacture payment success.
2. Fix the failed handler, binding or dependency. For a single approved event, supply the UUID as a psql
   variable `event_id`. Set `expected_status` to FAILED for exhausted publication, or SENT only for a confirmed
   dead-lettered delivery that now needs replay. Use an operator account and record the original attempt count.

```sql
SELECT consumer_name, processed_at FROM processed_messages WHERE event_id = :'event_id'::uuid;
UPDATE outbox_events
SET status='PENDING', attempts=0, next_attempt_at=now(), sent_at=NULL, last_error=NULL
WHERE id=:'event_id'::uuid AND status=:'expected_status' AND status IN ('SENT','FAILED')
  AND claim_token IS NULL
RETURNING id, event_type, status;
```

3. Expect exactly one row. The relay republishes the original envelope with its original UUID. If the event
   has multiple subscribers, their existing claims suppress completed effects. Verify SENT, the intended
   consumer claim, one correct business effect and no new DLQ arrival. Stop on any recurrence.
4. Retain the original DLQ record until verification. An operator can acknowledge that specific delivery
   using a manual-ack consumer after matching the UUID. Requeue unrelated deliveries. Never purge the queue
   or delete consumer claims to force replay.

## Rollback

Pause affected producers first. Drain or record queued and pending work, then disable the affected consumers
and relay if necessary. Preserve V13, RabbitMQ volumes and message IDs. Reconcile in-flight work before
restoring an earlier delivery path. Keep delayed jobs and real bank checks under the existing business rules.

## Isolated verification

From `backend`, run `./mvnw test -Dtest=OutboxRelayTest,MessagingContractTest`. The broker test stops and
restarts the **test container's** Rabbit application. It never needs access to the development broker.
