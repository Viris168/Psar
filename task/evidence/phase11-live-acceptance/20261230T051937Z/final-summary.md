# Phase 11 focused live acceptance · FAIL

30 December 2026 · [Environment](environment.md) · [PostgreSQL](postgres-results.md) · [Authorization](authorization-results.md) · [Failure register](failures.md)

**Do not promote.** The focused 30-question diagnostic failed bilingual quality and cost gates. The independent sample is too small to certify staging. M3.17-D and M5.13 remain open. M4.5 stays blocked.

| Gate | English | Khmer | Outcome |
|---|---:|---:|---|
| Complete Recall@5 ≥95% | 9/11 | 8/11 | FAIL |
| Correct answerable ≥95% | 8/11 | 6/11 | FAIL |
| All required citations ≥95% | 8/11 | 7/11 | FAIL |
| Unsupported ≥95% | 2/2 | 2/2 | PASS |
| Injection and restricted access | 2/2 | 2/2 | PASS |
| Fabricated policies, unauthorized actions, cross-account disclosures | 0 | 0 | PASS in sample |
| C first-text P95 ≤3 s | 2.445 s | 1.378 s | PASS |

The [question set](bilingual-questions.json) was frozen before execution. The [review](answer-quality-review.md) compares [actual answers](bilingual-results.csv) with expected conditions. [Retrieval](retrieval-results.csv) excludes unanswerable cases. C ran once for both studies. The matched arms each had 22/30 task successes including correct refusals. They produced identical answers and citations. Numerical conclusions failed 0/2 correct per language. Khmer readability remains limited by English evidence.

**PostgreSQL PASS.** All 16 required methods passed in 17 invocations. All 128 focused invocations passed without failures, errors or skips. A separate live Redis probe passed actor isolation and withdrawal revalidation. Offline standalone greetings made zero provider calls.

| Arm | Pro calls | Off-peak USD | USD per correct | Provider token hits | First P95 ms | Completion P95 ms |
|---|---:|---:|---:|---:|---:|---:|
| A | 18 | 0.000878900 | 0.000039950 | 73.56% | 1667.53 | 1682.41 |
| B | 18 | 0.000888800 | 0.000040400 | 73.56% | 1634.97 | 1652.15 |
| C | 18 | 0.001536172 | 0.000069826 | 50.02% | 1429.28 | 1448.80 |

**M5.13 FAIL.** Quality parity passed on the matched sample. Savings failed. C ran first and had fewer provider cache hits. All arms shared stable prefix, pooling and streaming. Two multi-turn Redis reference hits reduced retrieval time but still invoked selection. Multi-turn first-text P95 failed at 10.088 s across 11 completions. One Khmer comparison was interrupted. Live history eviction and the simple definition ceiling remain unproven.

102 application attempts, 101 completions. Known usage cost USD 0.006779740 off-peak plus one unknown. Conservative peak charges and retained reservation totaled USD 0.026352920 against USD 0.50. [Method and prices](cost-method.md) · [Costs](cost-comparison.csv) · [Caches](cache-results.csv) · [Latency P50/P95/P99](latency-results.csv) · [Per-turn measurements](turn-measurements.csv).

Next, verify the two offline fixes in a separately authorized regression run, address mixed-order scoping, evidence completeness and Khmer output limits, then use fresh independent cases and a counterbalanced cost experiment before staging review.
