# Six-turn diagnostic · 31 December 2026 UTC

**Closed after one execution.** Preflight passed on Docker Desktop desktop-linux with DeepSeek reachable. The run began at 08:03:45 UTC on c462099e1f5d8d0a98258cd2f8dad2d8e14cb785 with existing working changes. All six [scheduled turns](README.md) completed once. The [manifest](../../evidence/phase11-live-acceptance/m329-diagnostic/execution-manifest.json) has no pending position. No retry, full regression, database reset or rollout.

## First meaningful text and completion

[Checkpoints](../../evidence/phase11-live-acceptance/m329-diagnostic/checkpoints.json) show 4/6 within the 3,000 ms first-text target. Times are rounded to milliseconds. Token counts are input and output, with zero cached input reported.

| Turn | Arm | First text | Target | Completion | Tokens in / out | Output cap | Estimated USD |
|---|---|---:|---|---:|---:|---:|---:|
| D329-01 | C | 644 | Pass | 721 | 0 / 0 | Local | 0 |
| D329-02 | C | 301 | Pass | 358 | 0 / 0 | Local | 0 |
| D329-03 | C | 325 | Pass | 401 | 0 / 0 | Local | 0 |
| D329-04 | B | 3,512 | Miss | 3,537 | 134 / 97 | 200 | 0.000561000 |
| D329-05 | C | 4,139 | Miss | 10,241 | 184 / 383 | 500 | 0.001759560 |
| D329-06 | A | 2,054 | Pass | 3,072 | 131 / 51 | 1,024 | 0.000374880 |

## M3.29 · Local policy checks passed in sample

Each Khmer explanation matched the rubric and included the exact public excerpt and citation. All three expected pages ranked within five. No chat provider call occurred. Embedding, SQL and ranking are included in retrieval. All durations below are milliseconds.

| Turn | Citation | Rank | Embedding | SQL | Ranking | Retrieval | Selection | Meaning verified |
|---|---|---:|---:|---:|---:|---:|---:|---|
| 01 | fog.pdf p. 1 | 1 | 172.2 | 18.0 | 7.8 | 325.0 | 87.3 | Original debit card within nine business days after approval |
| 02 | lily.pdf p. 1 | 1 | 125.2 | 11.7 | 1.0 | 174.9 | 45.7 | Charger and cloth required, scratched glass excluded |
| 03 | pro.pdf p. 3 | 3 | 135.1 | 9.2 | 0.9 | 197.0 | 80.4 | Original digital invoice required, photocopy alone insufficient |

## M5.15 · Complete streams, two latency misses

Each DeepSeek V4 Pro call ended with `stop`, final usage and complete sentences. No truncation or unsupported store promise appeared. This sample did not exercise live length-stop recovery.

- D329-04 explained discontinued production or sale in Khmer without claiming stock was exhausted. Only 25 ms separated first text and completion.
- D329-05 covered wired use without charging and wireless mobility while traveling. The Khmer phrase “ខ្សែអាចទាក់ទាញ” is unclear for a snagging cable. The wireless price claim is too broad. Flag for language and accuracy review.
- D329-06 correctly contrasted a stationary trackball with mouse travel on a small desk, without promising universal comfort. Cursor speed depends on the user and settings.

Provider spans were 3,267, 10,136 and 2,798 ms respectively. They cover generation through termination. These traces cannot separate provider time to first token from sentence buffering. Independent Khmer review remains open.

## M5.16 · Accounting

The [final ledger](../../evidence/phase11-live-acceptance/m329-diagnostic/ledger-final.json) settled all six rows. The three paid calls used 449 input and 531 output tokens. The peak-rate estimate was USD 0.002695440 against USD 0.039267360, with no new hold. Historical archive verification confirmed all 90 closed attempts and both original holds. Combined settled estimates of USD 0.025984112 plus M022 at USD 0.011605440 and M514-038 at USD 0.014868480 give **USD 0.052458032 exposure** under USD 0.50. Arithmetic headroom of USD 0.447541968 grants no further authorization.

The business snapshots matched byte for byte. The standalone assessor rejected string timings in checkpoints.json. Offline assessment of the six original numeric turn files reproduced the [summary](../../evidence/phase11-live-acceptance/m329-diagnostic/summary.json), and their serialized contents matched the combined checkpoints and final ledger. No evidence was rewritten.

Different prompts across arms prevent a matched savings estimate. Production latency, provider invoices and broader acceptance remain unverified. M4.5 and rollout remain blocked.
