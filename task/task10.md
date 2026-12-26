# Task 10 — Phase 10: Dashboard & reports (3 agents in parallel)

A manager opens the dashboard, selects a month and sees how many orders were delivered, how much
revenue they generated and which products sold most. The manager can compare provinces and delivery
types, then check what needs restocking today. Switching from days to months preserves the totals.

**Integrated on task10/m4.** M0 `81b2f41` is the common base. A `ab2e94a`, B `1d382b1`
and C `5e6306b` merged in that order through `71752cb`. See [verification](#m4-verification).

Read first: [CLAUDE.md](../CLAUDE.md) (Modules, Frontend, Testing), [PRD.md](../PRD.md) §2.1,
§3.12 and week 21, [Task 4](task4.md) (order lifecycle), [Task 5](task5.md) (payments) and
[Task 9 jobs](task9-jobs.md) (daily summary). Check the current code before copying examples.

**Scope:** P1 dashboard for ADMIN and MANAGER. Excel sales export is a separate P2 background job.
Leave AI tools, stock adjustments, payment processing and other admin screens unchanged.

---

## Milestone plan

Target: the PRD's **week 21** dashboard milestone. Each row has a testable exit check.

| Milestone | Owner | Exit check |
|---|---|---|
| M0 — Shared contract | Lead | Agree on metrics, dates and permissions. Publish API examples and one fixture with expected totals. |
| M1 — Sales and revenue | A | Daily and monthly figures reconcile across COD, KHQR, discounts, refunds and date boundaries. |
| M2 — Products, delivery and stock | B | Product rankings and both order breakdowns match the fixture. Current low stock matches inventory. |
| M3 — Dashboard UI | C | ADMIN and MANAGER can filter and read all reports in English and Khmer on mobile and desktop. |
| M4 — Integration and demo | Lead + A/B/C | Verify live data, access controls, query performance and regression suites. Record results and update the phase tracker. |

M1–M3 start in parallel after M0. Integrate **A → B → C**. M4 requires all three.

## How the work is split

| | Agent A — Sales | Agent B — Breakdowns | Agent C — Dashboard |
|---|---|---|---|
| Branch | `task10/agent-a-sales` | `task10/agent-b-breakdowns` | `task10/agent-c-dashboard` |
| Builds | Revenue, order counts and time series | Product ranking, province and delivery counts, inventory contract tests | Route, filters, charts, tables, translations and states |
| Starts from | M0 order selection | Same selection and existing inventory API | M0 response fixtures |

## Permissions and report rules

- ADMIN and MANAGER can read every report. Reject anonymous requests with 401 and STAFF or CUSTOMER
  with 403. Enforce this on the server and guard both the navigation link and direct route.
- Return aggregates and product information only. Omit customer names, addresses, phones and payment references.
- Reports are read-only. They must work when RabbitMQ is unavailable.

### M0 metric definitions

The PRD names the reports but leaves the recognition date and revenue calculation open.

- Count each currently DELIVERED order once, on its first DELIVERED history timestamp. Include COD
  and KHQR. Exclude pending, cancelled and refunded orders. A later refund removes the sale from its
  original period. Label both geographic and delivery breakdowns as delivered orders.
- Sum stored `orders.total_amount` once per order in USD, including charged delivery after discounts.
  Never sum payment attempts, convert KHR receipts again or include subscription purchases.
  Use BigDecimal at scale 2. A zero-total delivery counts as an order.
- Rank by `sum(quantity - free_quantity)`. OrderItem.quantity includes free units. Omit zero-unit
  groups. Group by product identity, break ties by ascending public UUID and use the latest qualifying
  product name snapshot (delivery timestamp then order ID descending).
- Use the checkout province and delivery type snapshots. Each breakdown independently sums to the
  delivered count. Low stock is a live snapshot of active products at or below minimum stock.
- Accept inclusive ISO dates in Asia/Phnom_Penh. Query from local midnight through the exclusive
  start of the next day after the end date. Default the UI to month-to-date. Reject reversed,
  malformed or over-366-day ranges with 400. Fill missing buckets with zeros and clip partial months.

## Step 0 — shared contract (lead, local main)

1. Compare these definitions with the Phase 9 summary. Document differences in labels and examples.
   Check order history coverage and resolve any delivered orders missing a timestamp before sign-off.
2. Add the shared date-range validator, clock-based bounds and reusable delivered-order selection in
   the order module. Keep one row per order before joining items. Cover the selection in PostgreSQL.
3. Agree on response records, example JSON, page envelopes and error cases for the following routes.
   Put shared frontend types and mock responses in place so C can start without a running report API.
4. Confirm the existing inventory response and role guard. Review query plans before proposing an
   index migration. Reserve migration numbering and shared security edits for the lead.

### M0 API contract

New paths below are under `/api/admin/reports`. All take required `from` and `to` dates.

| GET path | Additional inputs | Response |
|---|---|---|
| `/sales` | `groupBy=DAY\|MONTH` | deliveredOrders, revenueUsd and chronological buckets with periodStart, deliveredOrders and revenueUsd |
| `/top-products` | page, size | Page of productId, name and unitsSold |
| `/by-province` | page, size | Page of province and deliveredOrders |
| `/by-delivery-type` | page, size | Page of deliveryType and deliveredOrders |

Use zero-based pages, maximum size 100. Sort breakdowns by count descending then label ascending.
Reuse `GET /api/admin/inventory/low-stock` with pagination and no report dates.

## Step 0 handoff

- A and B use `ReportRange` with required ISO LocalDate inputs and `DeliveredOrders.CTE` followed
  by a SELECT from `delivered`. Bind `DeliveredOrders.parameters(range)` using NamedParameterJdbcTemplate.
  The CTE exposes order_id, delivered_at, total_amount, province and delivery_type. Aggregate in SQL.
  Convert delivered_at to Asia/Phnom_Penh before truncating. Monthly periodStart is the first
  calendar day of the month even when the selected portion starts later. Require groupBy on sales.
- Phase 9 JobReminders.summary counts history events in the 24 hours ending at 21:00. This dashboard
  uses local calendar days and current order status. Its totals can change after a refund.
  OrderWorkflow saves history in the transition transaction. Orders missing delivery history are
  excluded. Never substitute checkout time.
- B uses public product UUIDs for productId. Resolve through the catalog service in bulk if needed.
  AdminInventoryController.lowStock already checks ADMIN/MANAGER and returns PageResponse of
  publicId, sku, name, quantity and minStock. Use the same roles on each new controller.
- C uses [report types](../frontend/src/types/reports.ts) and [JSON examples](../frontend/src/test/reportExamples.json).
  Each top-level response key is a separate request. For example, GET
  `/api/admin/reports/sales?from=2024-01-31&to=2024-02-01&groupBy=DAY` returns the sales object.
  Use page 0 and size 20 by default. Fixture UUIDs and SKUs are illustrative.
- Reuse ErrorResponse. Missing parameters return 400 VALIDATION_FAILED, conversion failures return
  400 MALFORMED_REQUEST and invalid date spans return 400 BAD_REQUEST. Example for a reversed range:

```json
{
  "code": "BAD_REQUEST",
  "message": "Expected 1 to 366 consecutive calendar days",
  "details": {},
  "timestamp": "2024-02-01T00:00:00Z"
}
```

### Shared test data

Call `ReportFixtures.seed(orders, catalog, jdbc)` inside a transactional integration test.
Use 2024 for the two dates below. Test data rolls back after each test. Active product A has two
units remaining at a minimum of two. The inactive product has zero and must be omitted.


Seed an isolated test range covering 31 January and 1 February in Cambodia. Use the same expected
values in backend integration tests, frontend mocks and the live walkthrough.

| Local delivery | Method | Province / type | Paid units | Final USD |
|---|---|---|---|---:|
| 31 Jan 23:59 | COD | Phnom Penh / CITY | A × 2, B × 1 | 12.50 |
| 1 Feb 00:00 | KHQR | Phnom Penh / CITY | B × 2 | 8.00 |

Expect **2 deliveries and $20.50**, with B ahead of A by 3 units to 2. January alone returns
$12.50. Add an unpaid order, a cancelled order, a refunded order and a failed payment attempt
without changing those totals. Include active stock exactly at minimum and inactive stock below it.

### Delivery history check

Before rollout, run this read-only check on the target database. Investigate any nonzero count
against the order audit trail before publishing reports. No migration is required for M0.

```sql
SELECT count(*) AS missing_delivery_history
FROM orders o
WHERE o.status = 'DELIVERED'
  AND NOT EXISTS (
      SELECT 1 FROM order_status_history h
      WHERE h.order_id = o.id AND h.status = 'DELIVERED'
  );
```

## File ownership

- Lead owns shared contracts, selection logic, shared test data, migration files and phase documentation.
- A owns sales-specific controller, service, repository, DTOs and tests under the order module.
- B owns separate breakdown classes and tests in order, plus inventory endpoint tests.
- C owns frontend API clients, dashboard feature, route, navigation, translations and UI tests.
- Coordinate shared changes through the lead. Preserve unrelated work already in the checkout.

## Agent A — Sales and revenue

### Build

- Aggregate in PostgreSQL by local day or month. Apply timestamp bounds before grouping.
- Derive summary totals from the same bucket results. Return zero totals for empty ranges.
- Keep the controller thin and handle unsupported grouping with the standard validation response.

### Tests (at least)

- Verify M0 totals, multi-item orders, repeat history, multiple payment attempts and KHR settlement.
- Cover discounts, waived delivery, zero totals, later refunds, leap day and a year boundary.
- Check both allowed roles, denied roles, anonymous access and invalid ranges.

## Agent B — Products, delivery and stock

### Build

- Reuse M0 selection. Join items only for product ranking. Count orders directly for province and type.
- Return stable pages with correct group counts. Preserve historical sales after product deactivation.
- Verify the existing inventory endpoint against the dashboard needs. Keep stock logic in inventory
  and catalog. Report any missing fields to the lead before changing a shared response.

### Tests (at least)

- Cover ties across pages, free units, renamed products and multiple provinces and delivery types.
- Reconcile all pages of each breakdown against M0. Test empty results and access on every endpoint.
- Check stock below, at and above minimum, inactive products and recovery after replenishment.

## Agent C — Dashboard UI

### Build

- Add `/admin/dashboard` and role-aware navigation alongside staff orders. Keep STAFF access to orders.
- Show delivered orders and USD revenue above a daily/monthly chart with an accessible data table.
  Include ranked products, province and delivery tables and a separately labelled current-stock panel.
- Use TanStack Query with filter and page values in query keys. Reset affected pages on range changes.
  Keep stock independent of dates. Prevent stale results from appearing under new filters.
- Translate labels, errors and empty states in English and Khmer. Provide panel-level retries,
  keyboard controls and readable mobile layouts. Distinguish a failed request from zero sales.

### Tests (at least)

- Check navigation and direct access for all roles. Denied users trigger no report requests.
- Test M0 totals, grouping changes, pagination, invalid dates, empty ranges and isolated failures.
- Verify Khmer labels and accessible chart values. Confirm stock stays current across date changes.

## Rules for every agent

Follow CLAUDE.md module boundaries. Use module services across boundaries, never another module's
repository or entities. Keep report queries bounded and avoid per-row lookups. Use isolated fixtures,
a controlled clock and fake payments. Run affected tests before handing off.

## Merge order

1. Lead reviews and commits M0. Branch all three workstreams from that commit.
2. Merge A, then B. Reconcile report totals and verify inventory permissions.
3. Merge C. Replace test mocks with live API calls for the walkthrough. Keep mocks in tests.
4. Lead runs M4 and records verification evidence before marking the phase complete.

## End-to-end walkthrough

1. Sign in as MANAGER with the M0 fixture. Verify $20.50, two deliveries and the product ranking.
2. Switch grouping, narrow to January and restore the full range. Check both breakdowns each time.
3. Replenish the low-stock item through the existing inventory flow. Refresh and verify it disappears
   while historical sales stay unchanged.
4. Repeat as ADMIN in Khmer at mobile width. Fail one panel and retry it without losing the filters.
5. Try direct dashboard and API access as STAFF, CUSTOMER and anonymous. Verify staff orders still work.

## M4 verification

Tested the combined code at `71752cb` on the integration branch. No changes to payment code
from the separate main working tree were included.

- Both `./mvnw test` and `./mvnw verify` passed 932 tests each with no skips.
- `npm test` passed 93 tests. Lint and the production build passed. Vite warned about the
  713 kB main JavaScript bundle before gzip. The run reused Agent C's installed dependencies.
- A temporary Chromium harness served the built frontend and sent API calls to Spring Boot with
  a disposable PostgreSQL 16 database, scheduling off and an unreachable RabbitMQ port.
  The test logged in through the API, then loaded the dashboard using the refresh session.
- MANAGER at 1366 px and ADMIN in Khmer at 375 px saw two deliveries and $20.50.
  Monthly grouping preserved the amount. January alone showed $12.50. Restoring both days
  restored $20.50. Products ranked B then A and both breakdowns counted two.
- Adding one unit through the inventory adjustment API removed A on stock refresh without
  changing sales. A simulated province HTTP 503 recovered on retry in Khmer. Neither viewport
  had horizontal page overflow.
- STAFF and CUSTOMER received 403 and anonymous requests received 401 on all five endpoints.
  Direct dashboard navigation redirected all three. STAFF could still load the orders API.

### Query review

PostgreSQL 16, EXPLAIN ANALYZE with buffers, single local samples. A rolled-back transaction
added 36,600 deliveries across leap year 2024, 109,800 history rows and 73,200 items across
two products and 25 province labels. The M0 fixture remained present. These are SQL timings
for the data queries, excluding separate page counts, catalog lookups and network time.

| Query | January (31 days) | Full year (366 days) |
|---|---:|---:|
| Daily sales | 23.8 ms | 79.1 ms |
| Top products | 32.7 ms | 217.6 ms |
| Province | 24.8 ms | 90.7 ms |
| Delivery type | 19.2 ms | 68.8 ms |

The first-delivery aggregate scanned history for both ranges to avoid counting repeat events.
The annual product query used a 4,160 kB external merge sort. No index migration was added.
Before scaling, repeat with realistic catalog diversity and concurrent requests. Check the cost
of sorting item snapshots and retrieving large ties. The existing-data history check below
is still required on the rollout database.

## Done when

- [x] M0 — Metric definitions documented, shared selection tested and fixtures committed.
  Local verification passed 905 backend tests, 82 frontend tests and the frontend build.
  The PostgreSQL fixture verified the midnight boundary, repeated delivery and refund exclusion.
- [ ] Check existing delivery history before rollout. Local Compose PostgreSQL was offline and
  the default localhost login failed. The existing-data count remains unknown.
- [x] M1 — Sales totals and date boundaries verified in PostgreSQL.
- [x] M2 — Product rankings, breakdowns and current stock verified.
- [x] M3 — English and Khmer dashboard passes role, filter and accessibility tests.
- [x] M4 — Live walkthrough, query review and regression suites pass.
- [x] Document report semantics and deferred P2 export. Update architecture.md and CLAUDE.md
      to Phase 10 done, next Phase 11 (AI chatbot).
