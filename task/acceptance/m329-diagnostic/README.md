# M3.29 and M5.15 · Six-turn diagnostic

**Closed 31 December 2026. [Results and review](results.md). Do not run again.**

**Authorized once on 30 December 2026, up to USD 0.039267360 inside the USD 0.50 shared ceiling.** The user authorized only the six cases below. The historical archive checker continues to report blocked admission for general paid runs. Both holds remain intact. No authorization for further benchmarks, retries, full regression or rollout. The prior v1 runner is retired. The [locked cases](../../../backend/src/test/resources/m329-diagnostic.json) use six fresh questions. Only the question and language may enter chat input, along with a new client ID. Keep review notes, expected pages, retrieval fixtures and answer keys outside model input.

| Order | Arm and actor | Probe | Required behavior | Maximum USD |
|---|---|---|---|---:|
| D329-01 | C · 1 | Khmer FM637 refund | Local, fog.pdf page 1 | 0 |
| D329-02 | C · 1 | Khmer SL253 exchange | Local, lily.pdf page 1 | 0 |
| D329-03 | C · 1 | Khmer SW925 proof of purchase | Local, pro.pdf page 3 | 0 |
| D329-04 | B · 3 | Khmer definition of discontinued | 200-token limit | 0.011605440 |
| D329-05 | C · 4 | Khmer headphone comparison | 500-token limit | 0.012793440 |
| D329-06 | A · 2 | English trackball comparison | 1,024-token limit | 0.014868480 |

## Historical execution procedure · authorization consumed

The [runner](../../../scripts/m329/run.py) uses the existing local CPU Ollama image by default. It preflights dependencies, builds offline, creates isolated services, seeds fixtures and validates the index before allocating any diagnostic positions. It needs the worktree .env, cached Maven dependencies and ChatControllerTest classpath, Docker images, the existing read-only embedding volume, Java, psql and DeepSeek network access.

```sh
cd ~/Documents/Java/psar-skeleton/psar-task11-a &&
python3 -B scripts/m329/run.py --live
```

Omitting the flag performs dependency checks only. The optional --setup-only flag uses a dummy key and creates no diagnostic positions. Never rerun after an attempt. If stopped, inspect the manifest, individual checkpoints and final ledger under task/evidence/phase11-live-acceptance/m329-diagnostic. Never delete the directory to start over. The manifest hold is conservative pending reconciliation and overlaps the pending ledger row. Do not add the same reservation twice.

Local review compares the full Khmer answer and public excerpt to the expected text, checks citation identity and top-five evidence, and enforces the 3,000 ms first-text limit before any paid permit. A completed run writes summary.json and checkpoints.json for manual language and completeness review. The runner never promotes changes.

## Accounting and stop conditions

The authorized maximum of USD 0.039267360 assumes 8,192 uncached input tokens per paid turn and the archived peak rates. It fits inside the existing headroom. It is neither spent nor held. Both prior holds remain in the USD 0.049762592 exposure. At the maximum, total exposure would reach USD 0.089029952. The published V4 Pro peak rates matched the archived price on 30 December. The runner checks the configured price and refuses incompatible lower limits. Authorization expires on the first attempted run.

The runner uses one disposable seeded database, the [six-position guard](guard.sql), fresh isolated conversations, the existing arm settings and a single locked evidence directory named m329-diagnostic. Create durable checkpoints before dispatch. Deny provider permits for turns 1–3. Stop before the paid phase if local evidence, timing or answer review fails. Give each remaining position at most one provider permit. Check the ledger, business snapshots and response after each position. Never retry, resume, change arms or reuse any of the 90 closed positions. Stop on a timeout, wrong route or price, failed or incomplete stream, unknown usage, snapshot change, or budget mismatch. Preserve any unsettled reservation. A length stop with valid final usage is still an answer failure.

## Measurements and review

Keep first meaningful text and completion time separate. Report every first-text reading against 3,000 ms. For local answers inspect embedding, SQL, ranking, retrieval and selection spans. Confirm no provider activity, top-five retrieval and exact citation. Review Khmer meaning against the rubric. For generated replies check final usage, finish reason, sentence completion, language, accuracy, both comparison options and absence of unsupported promises. Record a truncation even if the visible output ends at a safe sentence boundary. Do not infer a production latency distribution, savings or rollout readiness from six turns.

## Offline commands

Run from the worktree root. The preparation command checks archived identities, both holds, prompt freshness, the frozen schedule and guard hashes, and the proposed limit. The assessor accepts an ordered JSON array of six sanitized turn checkpoints in the existing runner format, with decimals serialized as strings or numbers. It does not grant approval or replace qualitative review.

```sh
python3 -B scripts/m329/diagnostic.py
python3 -B scripts/m329/test_diagnostic.py
```

Six offline checks passed for timing, accounting, replay protection, missing usage, unexpected provider calls, truncation and single-user PostgreSQL enforcement. The focused Java method M329LocalLookupTest.diagnosticRoutesUseOnlyLocalFixtures also passed for all six prompts. The three local answers used fixed public candidate pages with a fail-on-call selector. Live retrieval, latency and generated answer quality remain unmeasured.


## Implementation checks

27 focused offline tests passed across the new runner (5), diagnostic and SQL checks (6), shared transport (13) and closed archive checks (3). The instrumented Java build compiled offline. The managed terminal refused Docker and direct DNS resolution, leaving zero submissions from this session. No fresh results or live latency claims are included.
