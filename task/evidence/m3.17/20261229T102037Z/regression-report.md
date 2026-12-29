# Regression

| Run | Passed | Failed | Errors | Skipped |
|---|---:|---:|---:|---:|
| Initial backend Maven verify | 1053 | 0 | 0 | 0 |
| Final backend Maven verify | 1059 | 0 | 0 | 0 |
| Frontend Vitest, 25 files | 112 | 0 | 0 | 0 |

Frontend lint and production build passed with a chunk-size warning. The frontend application was unchanged. Final backend suite counts were taken from Surefire XML and reconciled with the Maven total. See regression.csv and provider-resilience.csv for individual suites and named controlled tests. Maven verify includes packaging. The separately invoked PolicyBenchmarkIT is excluded from these totals. Original and independent live acceptance failed their assertions. A real provider outage and two initial provider selection errors also stopped earlier attempts.

Commands and environment are in method.md. The earlier historical 1,045 tests and offline replays are not included.
