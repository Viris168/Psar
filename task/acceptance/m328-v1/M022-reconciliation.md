# M022 · 30 December 2026

**Hourly usage reconciled by subtraction. Final invoice amount unverified.** The [DeepSeek usage dashboard](https://platform.deepseek.com/usage) showed one billed key series and 15 Pro requests between 17:00 and 18:00 GMT+7. The [recorded totals](m022-hour.json) cover 10:00–11:00 UTC. The only incomplete provider record in that interval was [M022](../../evidence/phase11-live-acceptance/20261230T100620Z/turns/M022.json) at 10:10:02.990225 UTC. MT03 belongs to a different hour.

| Source | Calls | Cache hits | Uncached input | Output | Total tokens |
|---|---:|---:|---:|---:|---:|
| DeepSeek hourly aggregate | 15 | 640 | 1749 | 1321 | 3710 |
| Settled PSAR calls | 14 | 640 | 1631 | 1121 | 3392 |
| Attributed to M022 | 1 | 0 | 118 | 200 | 318 |

The attribution assumes the matching 15 requests were the archived calls. No individual provider request ID or invoice line was available. The hourly tooltip showed less than USD 0.01. The [corrected off-peak estimate](M022-pricing-check.md) is USD 0.000473880 for M022 and USD 0.003784000 across the hour. For comparison, using the archived peak rates, (118 × 1.32 + 200 × 3.96) / 1,000,000 gives USD 0.000947760. Adding the previous USD 0.006620240 in estimates gives USD 0.007568000. This estimate does not change the failed outcome or settle the archived ledger.

Keep the USD 0.011605440 reservation in the conservative budget instead of adding it to the inferred charge. Prior exposure is USD 0.018225680. The [v1 guard](guard.sql) reserves that exposure by limiting fresh usage to USD 0.481774320. Lower both driver and database limits for any further spend before starting. Never reset the allowance between arms.

The user authorized this run under the shared USD 0.50 ceiling. The terminal denied both Docker endpoints and could not resolve api.deepseek.com. No new submissions, replay, rollout or full regression. The archived 37 attempts remain closed. A network-enabled runner still needs the live driver and an authoritative charge or confirmed provider pricing for final billing clearance.

Offline checks passed with 17 schedule and reconciliation tests and two ledger tests covering both guard limits. Run from the Phase 11 worktree.

```sh
python3 -B scripts/m513/reconciliation.py  # informational exit 2 while the invoice is open
(cd scripts/m513 && python3 -B -m unittest test_matched test_history_probe test_fresh test_reconciliation)
python3 -B scripts/m514/test_spending_guard.py
```
