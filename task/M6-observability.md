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

### Focused acceptance · 29 December 2026

In the working tree based on `8e35218`, the dashboard passed 8/8 focused Vitest checks, TypeScript compilation and scoped oxlint. One new test initially failed because a daily cap of $0.11 and $0.022 remaining missed the 80% warning. The dashboard now converts each value to the ledger's nine decimal places before subtraction. The warning fires at exactly 80% and stays off one nanodollar below it. The empty dashboard now displays the no-requests message once.

Chromium 159.0.8154.6 passed all 20 controlled browser cases. The matrix crossed English and Khmer with 375 and 1440 pixel layouts and five identities. All four admin cases checked totals, cache rates, models, cohorts, completion percentiles, warnings, page width, hiding stale values after a 403 and returning to an empty report. All 16 other cases (staff, manager, customer and anonymous) redirected without requesting metrics. The probe intercepts authentication and reporting with synthetic responses. It validates the real browser UI only. End-to-end authenticated browser access against Spring, server-side revocation and provider billing require separate evidence.

Run the Vite server in frontend with `VITE_API_URL=/api npm run dev -- --host 127.0.0.1 --strictPort --port 5186`. From the repository root run `node scripts/verify-phase11-m6-browser.cjs` with playwright-core on the Node module path and Chromium installed. Set `CHROMIUM_PATH` to choose an existing executable and `M6_SCREENSHOTS` to an output directory for synthetic dashboard images.

### Spring and PostgreSQL browser follow-up

A separate Chromium run used Vite, real Spring login, V20 PostgreSQL and synthetic accounts. No API responses were intercepted. Four dashboard loads passed with English and Khmer at 375 and 1440 pixels. Each matched a seeded row with 172 input tokens, 80 cached tokens and USD 0.088 of a USD 0.11 cap. The UI showed the expected balance of USD 0.022 and both budget and latency alerts. No page-level horizontal overflow was detected. These amounts are fixtures.

The endpoint returned 401 for anonymous access, 403 for customer, staff and manager, and 200 with no-store for admin. Demoting the admin to staff and reusing the same JWT returned 403. This closes the dashboard authentication check. Provider billing remains outside this run.

[English desktop](evidence/m456/live-en-1440.png) · [English mobile](evidence/m456/live-en-375.png) · [Khmer desktop](evidence/m456/live-km-1440.png) · [Khmer mobile](evidence/m456/live-km-375.png)
