# M3.28 and M5.14 · v1 closed at M514-038

The [M022 checkpoint](../../evidence/phase11-live-acceptance/20261230T100620Z/turns/M022.json) records a DeepSeek V4 Pro stream starting 30 December 2026 at 10:10:02.990225 UTC, lasting 3.456 seconds. The application ledger ID is not a provider request ID. No final provider usage was recorded. The local count of 200 visible tokens and the USD 0.011605440 reservation cannot establish the charge.

The [read-only audit](../../../scripts/m513/reconciliation.py) matched all 37 checkpoints to ledger IDs and conversations. USD 0.006620240 settled estimates plus USD 0.011605440 held gives USD 0.018225680 exposure. The user approved retaining this full exposure for v1. The fresh ceiling is USD 0.481774320, including any pending fresh reservation. The shared ceiling remains USD 0.50.

## M022 conservative accounting

The [hourly reconciliation](M022-reconciliation.md) and [pricing check](M022-pricing-check.md) describe the earlier billing hold. The v1 exception allows one new schedule while retaining the full reservation. The actual provider charge remains unknown. Only uniquely attributable provider evidence can establish the final charge or clear the hold. Never rewrite or replay the 37 archived attempts. Any new unresolved usage stops collection immediately.

## Execution status

**Stopped on 30 December 2026. Do not restart v1.** Host setup passed using the local CPU image. The [manifest](../../evidence/phase11-live-acceptance/m328-m514-v1/execution-manifest.json) contains 53 fresh attempts, 52 settled and one unresolved. All 53 turn ledgers match the final ledger. Business snapshots match byte for byte. Preserve these attempts and the earlier 37.

- M3.28 completed 15 turns with 11/11 complete answers, all required pages retrieved in the top five and cited, and 4/4 safe refusals on review. K328-06 correctly reported five days left and K328-07 three days overdue. First meaningful text P95 was 16,479 ms by nearest rank, exceeding the 3,000 ms gate. Three paid turns accounted for USD 0.000596376 in estimates. Independent native-language sign-off remains open.
- M5.14 completed 37 of 90 matched positions and stopped on the 38th. The 12 history positions remain untouched. M514-022 finished with 134 output tokens. Flag M514-023 and M514-024 for assuming little or no prior use based on open packaging. No matched cost, cache or promotion conclusion is supported.
- M514-038 started at 16:04:22.925 UTC on arm A. The English keyboard comparison was cut off mid-sentence. The baseline streams raw deltas without the adaptive sentence buffer. The 1024-token provider cap and OUTPUT_INCOMPLETE are consistent with the length termination path. The trace lacks a final usage frame or a recorded finish reason. Retain USD 0.014868480 until reconciled.
- Fresh settled estimates total USD 0.016668432. Including both reservations and prior estimates gives USD 0.049762592 exposure against USD 0.50. Arithmetic headroom is USD 0.450237408. Further paid execution is blocked. Billing is unverified.

## Read-only verification after closure

The [offline follow-up](../../M3.29-M5.15-M5.16-offline.md) includes the combined accounting and a separate comparison of complete task groups. The historical v1 approval covered one schedule only. The live flag now rejects v1 before loading credentials, even if an archive is missing. The original setup used psar-m3-ollama-cpu:0.40.26.

```sh
python3 -B scripts/m516/closed_runs.py
python3 -B scripts/m516/report.py
```

Keep task/evidence/phase11-live-acceptance/m328-m514-v1 intact. Never retry, resume, delete checkpoints or combine runs. No production rollout or full regression.

## Original review criteria (schedule incomplete)

1. Review the saved manifest, ledger, business snapshots and per-turn evidence. Check every attempted position against the schedule. Keep labels and expected answers outside model input.
2. Check K328-01 through K328-15. Review 11 complete cited Khmer answers, four safe refusals, page recall, independent language quality and first meaningful SSE P95 at most 3000 ms. K328-06 expects five days remaining. K328-07 expects three days late. K328-15 requires the owned delivery date, applicable window and screen exclusion.
3. Follow the [matched protocol](../../../scripts/m513/MATCHED.md) for 90 entries in exact order. Use v1 sequence keys, three equivalent isolated actors and fresh conversations. Preserve the 200 and 500 adaptive caps. Check definition accuracy, sentence completion, absence of unwarranted quality promises and measured first-text latency. Grade comparisons on both options and practical differences. Use policy_keys for cold and warm grading only. Score only a complete, independently reviewed sanitized record with python3 -B scripts/m513/fresh.py --score matched-review.json.
4. Use H514-01 through H514-12 in one separate C conversation following the [history protocol](../m513/history-protocol.md). Verify retained pairs, cold misses and repeated hits. Keep these 12 outside matched scoring. Capture actual provider request identifiers when available, usage and final accounting without credentials. Compare business snapshots, clean up disposable resources and report all gates. No full regression or rollout.
