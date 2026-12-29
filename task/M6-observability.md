# M6 · AI usage and alerts

Open **Admin → AI usage** at `/admin/ai-metrics`. The English and Khmer page loads `GET /api/admin/ai/metrics` when opened or refreshed. Only an authenticated ADMIN with a currently active administrator role may read it. The server sends a no-store response. It returns aggregates only. Request identifiers, prompts, tool data, customer details and credentials stay out of the report.

| Scope | How to read the report |
|---|---|
| M6.1 Usage | Today's recorded turns and the last seven UTC days with activity. No rows means no recorded usage, including when accounting is disabled. |
| M6.2 Tracing | The chat worker's debug event correlates client message ID and usage UUID. Restrict access to diagnostic logs. The dashboard does not expose individual traces. |
| M6.3 Costs | Input includes cached tokens. A missing cached count makes the aggregate unavailable. Asterisks flag incomplete estimates. Reservations reduce the remaining cap. An unpriced request without a reservation makes the balance unknown. Figures are estimates, never invoices. |
| M6.4 Cache | Policy reference and embedding hit rates are separate. Rejected or corrupt entries count as misses. Counters cover this application process since startup and reset on restart. No lookups yield a dash. |
| M6.5 Latency and errors | P50, P95 and P99 measure successful turn completion in milliseconds. These do not certify time to first meaningful SSE text. Failed turns include local failures. HTTP 429 counts are a subset of observed errors. Pre-admission rejections outside the ledger are excluded. |
| M6.6 Dashboard | Compare routes, models and cohorts by recorded requests, outcomes, latency and estimated cost. Cost per completed turn divides group spend by successes only when all estimates are known. Completion measures execution, not answer correctness. |
| M6.7 Alerts | Thresholds appear in the dashboard on a report refresh. There is no background notification service. |

## Alert settings

| Setting | Default | Condition |
|---|---:|---|
| AI_METRICS_BUDGET_PERCENT | 80 | Spent plus held funds reach this share of the active daily budget |
| AI_METRICS_FAILURE_PERCENT | 5 | Failures reach this share of successes plus failures |
| AI_METRICS_PROVIDER_P95_MS | 3000 | A non-local route exceeds the completion threshold |

Inspect unpriced or pending entries before increasing budgets. Compare failures, HTTP 429 and blocks separately. For a latency alert, check the sample size and route before changing model selection. The dashboard does not change routing, caching or admission controls.

## M6.8 Verification

Run `./mvnw test -Dtest=AiMetricsTest,PolicyReliabilityTest` in backend and `npm test -- src/features/dashboard/AiMetricsPage.test.tsx` in frontend. The focused tests exercise UTC cutoffs, mixed usage and missing prices, administrator checks, empty results, labels, alerts, redirects and stale data after a failed refresh. Use the separate controlled PostgreSQL UsageDashboardIT to check V20 and the model adapter together. The focused tests do not certify a production rollout, live billing reconciliation, cross-instance cache totals or real mobile and desktop browser layouts.
