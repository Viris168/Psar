# M3.17 FAILED · M3 remains open

Run started 2026-12-29 10:20:37 UTC on task11/agent-a-chat at 658be23b7aa28a7d6a521829a4c3c7579fb9b39a with uncommitted M3.14–16 and the fixes in this worktree. Do not start M4. No merge, push or default promotion.

| Live evaluation | Recall@5 EN / KM / mixed | Reviewed answers EN / KM / mixed | Required citations | Unsupported |
|---|---|---|---|---|
| Fresh | 100 / 100 / 100% | 50/50 · 50/50 · 10/10 | 110/110 | 40/40 |
| Original | 100 / 100 / 100% | 50/50 · 50/50 · 10/10 | 110/110 | 40/40 |
| Independent | 80 / 68 / 100% | 36/50 · 28/50 · 10/10 | 82/110 | 39/40 |

The independent quality gate failed. A post-fix retrieval diagnostic improved English to 99% and Khmer to 76%. Mixed remained 100%. Ten missing alias mappings and Khmer word-boundary problems remain. A separate 15-question live diagnostic passed 8/8 supported and 7/7 unsupported. Do not treat that as reacceptance. Two ambiguous holdout questions share identical wording with incompatible expected products. All rows are retained. Khmer-only comprehension of English exception text requires independent review.

The real first-text SSE gate failed. Gemini P95 was 6999.2 ms over 20 completed requests. Local P95 was 622.9 ms over 29, unsupported 502.1 ms over 29 and concurrent local 389.1 ms over 20. Admission failures are reported separately. Original English in-process answer P95 of 3029 ms also failed. Fresh and original answered all 300 with 180 direct lookups, 40 Gemini calls and 80 local abstentions. Across matched historical questions calls fell 68 to 16. Do not generalize that reduction to the independent set.

Frontend 112/112, lint and build passed. Final backend verify 1059/1059. Authenticated matrix 12/12. Observed recovery and isolation probes passed. The remaining release work includes new unambiguous bilingual holdouts, reliable model and category disambiguation, complete conditions and numerical conclusions, unsupported applicability checks, broader adversarial and mixed fault verification, repeated end-to-end validation on the same final revision and representative provider latency below three seconds. Default flags remain off. The earlier 450 live answers preceded the later vocabulary and order fixes.

[Method and reproduction](method.md) · [Review](quality-review.md) · [Latency](latency-notes.md) · [Cache](cache-report.md) · [Usage](usage.md) · [Security](security-report.md) · [Recovery](recovery-report.md) · [Browser](browser-report.md) · [Regression](regression-report.md)
