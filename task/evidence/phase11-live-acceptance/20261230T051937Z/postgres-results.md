# PostgreSQL acceptance · PASS

On 30 December 2026 the required 16 methods ran as **17 passing invocations**, with 0 failures, 0 errors and 0 skips. Surefire counts the two provider parameters separately when enabled. [Raw counts](surefire-summary.txt) cover three sequential offline Maven runs under Java 21.0.7 with wrapper 3.9.11.

| Suite | Methods | Invocations | Scope |
|---|---:|---:|---|
| CostLedgerIT | 15 | 15 | PostgreSQL 16.16 |
| UsageDashboardIT | 1 | 2 | Same database, two controlled streaming adapters |
| Other focused suites | 92 | 110 | MVC, unit, HTTP fixtures, PostgreSQL and Redis history |
| PolicyIntegrationTest | 1 | 1 | Real PostgreSQL and Redis, fixture vectors |
| Total | 109 | 128 | All passed |

The parameterized methods are UsageDashboardIT (2), M4ToolAccessTest (8), AdaptiveProviderOptionsTest (3), PolicyTest (6) and two DeepSeekChatModelTest methods (3 each). All other methods ran once. Provider names in these tests identify synthetic fixtures. No external inference occurred.

## Execution

A fresh loopback-only Docker database on tmpfs had pgvector 0.8.7 installed. Each required invocation created its own schema and applied V20. PSAR_TEST_PG_URL was supplied privately to Maven. The scratch container was stopped and automatically removed after the alias probe. No existing volumes were involved.

```sh
cd backend
./mvnw -o test -Dtest=CostLedgerIT,UsageDashboardIT
./mvnw -o test -Dtest=CostLedgerTest,AiMetricsTest,ChatControllerTest,M4ToolAccessTest,PublicAliasVisibilityTest,PublicProductAliasServiceTest,LocalRepliesTest,AdaptiveProviderOptionsTest,PromptPrefixTest,HistoryCacheTest,PolicyTest,PolicyReliabilityTest,DeepSeekChatModelTest
./mvnw -o test -Dtest=PolicyIntegrationTest
```

| Checks | Verified behavior |
|---|---|
| 1, 4, 5 | One global reservation admitted 1 of 6 concurrent requests. PostgreSQL recorded five blocked rows and retained the unresolved charge. |
| 2, 3 | User limits carried across chats while another user could proceed. The conversation cap blocked a repeat in the same chat while a fresh chat could proceed. USD limits were exercised separately. |
| 6, 7 | Cached and uncached pricing, snapshot retention, duplicate final frames, higher fallback price, inconsistent usage and missing usage were checked. |
| 8 | Cancellation after partial usage kept an unsettled FAILED reservation. MVC tests also covered disconnect, timeout, cancellation ownership and retry. |
| 9 | Moving an earlier row back 24 hours allowed a fresh UTC daily admission and retained both records. |
| 10, 11 | A five-token selector allowance reserved 95 tokens and USD 0.000095. A larger request was blocked. A local turn settled at zero tokens and USD 0. |
| 12 | Each controlled dashboard case aggregated two successes, 50 input and 3 output tokens. Synthetic spend was USD 0.000047 with 10 cached tokens and USD 0.000056 without cache metadata. |
| 13–16 | See [authorization checks](authorization-results.md). |

## Alias query · PASS with scaling risk

[Standalone probe](AliasProbe.java.txt) ran against fresh Flyway V1–V20 tables. It used the production repository annotation, Hibernate, the production phrase generator and a limit of 101. All **33 executions** returned exactly PK1 and PK4, covering active root and child products. PK2 had an inactive category, PK3 had an inactive parent and PK5 was inactive. Another 50,000 synthetic products gave 50,005 rows in total. Records were rolled back.

| Query | Phrases | n | P50 ms | P95 ms | P99 ms | Separate EXPLAIN execution ms |
|---|---:|---:|---:|---:|---:|---:|
| English name | 3 | 10 | 57.39 | 64.13 | 64.13 | 52.325 |
| Continuous Khmer | 75 | 10 | 52.85 | 57.36 | 57.36 | 48.012 |
| Five SKUs | 15 | 10 | 51.38 | 56.38 | 56.38 | 47.589 |

[Plans and samples](alias-plans.txt) show nearest-rank query timings after one warm-up per input, including Hibernate and JDBC, excluding phrase generation. The SKU index supplied ordering. All plans scanned the full catalog, removing 50,001 products at the filter before visibility joins. The row limit bounds results but does little for rare matches. Consider benchmarking expression indexes for the normalized SKU and both names at higher cardinality before a migration. These synthetic results establish neither a production SLA nor SSE latency.
