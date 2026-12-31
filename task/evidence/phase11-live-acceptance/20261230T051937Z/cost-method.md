# M5.13 focused live acceptance · FAIL

## Execution and controls

The only live driver was [run.py](run.py). It checked the frozen SHA-256 and serialized C, A, B and then the 12-turn C session on loopback. The first independent C observations also supplied M3.17-D. Each matched turn had its own conversation. The follow-up session retained one synthetic customer and one conversation ID. An exclusive file lock, durable per-ID checkpoints before submission and after the stream, and no retries protected the 102-attempt limit. All 102 slots were used. Do not rerun the driver against this evaluation.

All servers shared PostgreSQL. The driver reconciled prior reservations and costs before each message and conservatively allowed for 8,192 input and 1,024 output tokens at peak, USD 0.01486848. The application also reserved at the effective cap and enforced USD 0.50 per day. A [scratch-only trigger](guard.sql) checked the aggregate across days and arms under the same advisory lock, retaining unsettled reservations. No provider fallback, treatment routing or paid greeting probes were enabled.

| Feature | A | B | C |
|---|---|---|---|
| Local standalone replies | Off | On | On |
| Adaptive budgets | Off, 1,024 | 32 selector, 200 simple, 500 comparison, 1,000 complex | Same as B |
| Redis and retrieval caching | Off | Off | On |
| Stable prompt prefix, pooled HTTP, streaming, real embeddings, reranking, safety and grounding | On | On | On |

[Trace instrumentation](instrument.py) compiled temporary copies ahead of the normal classes. It captured route, prompt message counts for chat, provider cap, finish and actual usage data, passage identifiers, timings and Redis counter changes. It recomputed the pure fusion and reranking views over the same returned candidates for measurement. This and local file writes add overhead. Nothing substituted a provider, candidate, answer or classifier. Client latency starts at authenticated message submission, excludes conversation creation and ends at the first delta containing a letter or digit or at stream closure. No loading messages were observed. [Latency percentiles](latency-results.csv) use nearest rank on completed turns, with stream errors separate. Cold denotes a vector miss, warm an evidence reference hit. Disabled caches had zero observations.

## Pricing snapshot and outcome

The [DeepSeek pricing page](https://api-docs.deepseek.com/quick_start/pricing/) on 30 December 2026 listed deepseek-v4-pro (DeepSeek-V4-Pro-0813) and deepseek-flash (DeepSeek-V4.1-Flash-1214). Only Pro was requested. USD per million uncached input, cached input and output tokens was 1.32, 0.044 and 3.96 peak and 0.66, 0.022 and 1.98 off-peak. All calls fell between 05:23 and 05:26 UTC inside the 04:00–06:00 off-peak window. Estimates exclude credits. No invoice was checked.

[report.py](report.py) reconciles hit plus miss with input, input plus output with total and the sum of tokens times their rates divided by one million with each known peak ledger charge. [Cost comparison](cost-comparison.csv) uses known metadata only, with unknowns and held peak reservations separate. Cost per correct divides each matched total by the 22 reviewed successes. [Provider hit rates](cache-results.csv) use reported cached tokens divided by cached plus uncached tokens. The interrupted request contributes neither hits nor misses.

All three arms had 25 policy and five mixed routes, 18 provider requests and 12 bypasses. No standalone social prompts occurred. The offline ChatControllerTest standaloneBilingualGreetingsRemainAuthorizedCommittedAndReplayableWithoutProvider and three LocalRepliesTest checks passed in the [focused suite](surefire-summary.txt). Selector caps fell from 1,024 to 32. Each selector finished normally. Answers and ordered citations were identical across arms. Savings, computed as 100 × (earlier cost − later cost) / earlier cost, were **−1.126% A to B, −72.837% B to C and −74.783% A to C**. B used five more generated tokens than A. C ran first and had 1,024 fewer provider-cached tokens than either subsequent arm. Provider-side inter-run reuse can bias the comparison. These observations cannot isolate a Redis cost effect or savings from pooling or prefix structure.

For all 102 attempts, 64 of 65 provider requests reported usage. Known estimates were USD 0.006779740 off-peak or USD 0.013559480 at peak. The unresolved MT03 reserve was USD 0.012793440 at peak. Peak accounted plus held was USD 0.026352920. Treat the actual MT03 charge as unknown.

## Twelve-turn review

The [individual measurements](turn-measurements.csv) include latency and usage per request. [Raw checkpoints](turns/) preserve prompts, responses and citations. This session was a cache and performance probe outside the matched denominator.

| Turns | Review |
|---|---|
| MT01, MT02, MT04, MT12 | Discovery, budget and price follow-ups reached general chat without catalog prices. The assistant acknowledged the limitation and did not calculate the remaining budget. |
| MT03 | The Khmer comparison ended mid-word with AI_RATE_LIMITED. [Offline token check](CheckLimits.java.txt) measured 498 estimated tokens already visible at a 500 cap. The local delta guard rejects excess text before sending it. No provider stop or usage arrived. MT02 had 879 local estimated tokens against 686 reported, so the estimators differ. No evidence of HTTP 429. Existing controller tests require the local cap. Keeping this safety guard means comparison completeness fails here. |
| MT05 | The Khmer definition used the policy route because the question contained warranty. Empty final evidence led to abstention. The 200-token definition cap remains untested live. Retrieval alone took 10,058 ms. |
| MT06, MT09 | Correct 23-month warranty. Cold retrieval took 5,031 ms and warm retrieval 19 ms. |
| MT07 | Relevant bent-hinge exclusion reached the selector, but the assistant abstained. |
| MT08, MT11 | Correct deadline, charger and engraving exclusion. Cold retrieval took 52 ms and warm retrieval 17 ms. |
| MT10 | Both warranty pages were retrieved. The selected coverage page omitted the requested invoice requirement. |

The successful multi-turn P95 first-text latency was 10,088 ms (11 samples), failing the three-second target. Repeated evidence hits still sent a selector request. MT12 received eight chat messages, consistent with three prior eligible pairs plus the current turn and system message. Failed and policy/tool pairs are excluded by ChatMemory. Twelve turns did not force live eviction of six eligible pairs. History rollover therefore remains unproven live. The attempt cap precludes further paid or local application turns here. The observed truncation, unsupported definitions and lack of lower cost per correct answer preclude promotion.
