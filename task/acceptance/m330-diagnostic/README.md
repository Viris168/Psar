# M3.30 and M5.17 · 31 December 2026 · Closed

**13 of 16 replies delivered meaningful text within 3 seconds.** The three misses occurred on Khmer generation. All 16 streams completed and all ledger rows settled. No replay or further paid execution is authorized.

## Findings

| Group | Within 3 s | Median first text (ms) | Median provider first content (ms) | Median sentence wait (ms) |
|---|---:|---:|---:|---:|
| Khmer policies | 3/3 | 294 | — | — |
| Khmer definitions | 3/4 | 2,934 | 935 | 2,005 |
| Khmer comparisons | 2/4 | 2,932 | 882 | 2,098 |
| English comparisons | 3/3 | 1,400 | 822 | 545 |
| English definitions | 2/2 | 1,146 | 590 | 523 |

On D330-04, 08 and 09, the first nonblank provider content arrived in 803–1,176 ms. Waiting for a complete first sentence took 1,907–2,478 ms. This includes the time DeepSeek spent generating subsequent text. The measurements cannot isolate CPU cost or predict the effect of removing the buffer. Median sentence wait was 2,056 ms across eight generated Khmer replies and 524 ms across five English replies. The short Khmer rechargeable definition reached the user in 1,627 ms.

Prioritize a short, self-contained first sentence in Khmer. Put qualifications needed for accuracy in that sentence and optional examples later. Keep the existing protection against incomplete sentences. Evaluate with fresh prompts only under separate authorization. These small, sequential groups differ in topic, order and cache use. They establish neither production P95 nor savings.

## Timing and usage

[Fresh schedule](../../../backend/src/test/resources/m330-diagnostic.json) on c462099e1f5d8d0a98258cd2f8dad2d8e14cb785 plus working changes. The run began at 08:13:47 UTC using desktop-linux, isolated fixtures and arm C throughout. Each question used a new conversation. Three local policies preceded six 200-token definitions and seven 500-token comparisons interleaved by language and task. No production behavior changed.

All timings are milliseconds. Provider measures transport invocation to first decoded nonblank content, a proxy for first token. Handoff ends at the first nonblank buffer input. Wait ends at first nonblank release. Client first text and completion start at the message POST and include additional work. Input includes cached tokens. Costs use the configured DeepSeek V4 Pro peak snapshot.

| Turn | Provider | Handoff | Wait | First text | Completion | In / cached / out | Estimated USD |
|---|---:|---:|---:|---:|---:|---:|---:|
| D330-01 | — | — | — | 583.2 | 673.6 | 0 / 0 / 0 | 0 |
| D330-02 | — | — | — | 287.4 | 348.9 | 0 / 0 / 0 | 0 |
| D330-03 | — | — | — | 293.7 | 359.2 | 0 / 0 / 0 | 0 |
| D330-04 | 1175.9 | 2.2 | 1907.3 | 3157.4 | 3185.2 | 135 / 0 / 122 | 0.000661320 |
| D330-05 | 821.7 | 0.4 | 2102.3 | 2954.9 | 3007.1 | 135 / 0 / 134 | 0.000708840 |
| D330-06 | 1048.0 | 1.2 | 547.5 | 1627.3 | 1645.7 | 135 / 0 / 57 | 0.000403920 |
| D330-07 | 771.0 | 0.4 | 2110.9 | 2913.2 | 2930.2 | 135 / 0 / 112 | 0.000621720 |
| D330-08 | 961.7 | 0.4 | 2187.3 | 3181.7 | 5285.6 | 195 / 128 / 256 | 0.001107832 |
| D330-09 | 802.6 | 1.3 | 2477.9 | 3309.7 | 5694.1 | 188 / 128 / 315 | 0.001332232 |
| D330-10 | 630.0 | 0.4 | 2009.0 | 2682.1 | 4530.7 | 178 / 128 / 232 | 0.000990352 |
| D330-11 | 1072.0 | 0.9 | 1445.7 | 2553.5 | 4149.5 | 175 / 128 / 166 | 0.000725032 |
| D330-12 | 856.2 | 0.4 | 612.0 | 1496.1 | 1983.6 | 129 / 0 / 58 | 0.000399960 |
| D330-13 | 807.2 | 0.4 | 503.1 | 1345.3 | 1836.8 | 127 / 0 / 49 | 0.000361680 |
| D330-14 | 821.9 | 0.7 | 545.5 | 1400.0 | 1918.7 | 132 / 0 / 66 | 0.000435600 |
| D330-15 | 630.4 | 1.2 | 524.1 | 1191.6 | 1217.4 | 107 / 0 / 26 | 0.000244200 |
| D330-16 | 549.3 | 0.5 | 521.5 | 1099.6 | 1115.1 | 107 / 0 / 24 | 0.000236280 |

## Answer review

- 01–03 matched all three public excerpts and Khmer explanations. Each expected page ranked in the top five and was the sole citation. Refund method and nine business days after approval, exchange items and scratched-glass exclusion, and original digital invoice versus photocopy were all present. No chat provider call occurred.
- 04–07 gave the correct core meanings. Backlit and foldable were repetitive. Rechargeable was concise. Water-resistant preserved the limitation on protection.
- 08 and 12 compared carrying on stairs with rolling heavier luggage. The Khmer sentence about storage near a train seat was unclear.
- 09 covered wired power and wireless movement, but “ភាពវ័យឆ្លាត” conveys intelligence where freedom of movement was intended. Wired reliability was overstated.
- 10 and 13 covered breakage and durability. Weight depends on construction. The Khmer answer assumed thermal insulation and the English answer generalized taste differences.
- 11 and 14 addressed space and airflow. The Khmer phrasing about changing height was awkward and adjustability depends on the model.
- 15 and 16 explained backlighting and folding in a device context. The English backlighting definition was limited to screens.

All generated responses addressed the requested language and ended in complete sentences with final usage and finish reason stop. All comparisons covered both options. Independent Khmer fluency review and broader acceptance remain open.

## Accounting and verification

[Manifest](../../evidence/phase11-live-acceptance/m330-diagnostic/execution-manifest.json) · [Checkpoints](../../evidence/phase11-live-acceptance/m330-diagnostic/checkpoints.json) · [Summary](../../evidence/phase11-live-acceptance/m330-diagnostic/summary.json) · [Final ledger](../../evidence/phase11-live-acceptance/m330-diagnostic/ledger-final.json)

The 13 paid requests used 1,878 input tokens including 512 cached, and 1,617 output tokens. Estimated cost was USD 0.008228968 against the USD 0.180000000 authorization. Scheduled maximum reservations summed to USD 0.159186720. No pending position or new hold remains. Combined settled estimates are USD 0.034213080. M022 retains USD 0.011605440 and M514-038 retains USD 0.014868480. Total exposure is USD 0.060687000 under USD 0.50, leaving USD 0.439313000 arithmetic headroom. Actual invoices remain unverified.

The focused Java routing check and seven Python checks including PostgreSQL enforcement passed. Docker and DNS preflight passed. Run `python3 -B scripts/m330/review.py` from the worktree root for read-only verification. The 96 prior positions passed archive integrity checks. The new checkpoints agreed with the summary and ledger, and business snapshots matched. All 112 positions remain closed. No retry, database reset, full regression or rollout occurred. M4.5 remains blocked.
