# M3.27 and M5.13 live diagnostics · 30 December 2026 UTC

**Closed after 37 of 117 possible turns.** M022 failed with unknown usage. The shared [guard](../../../acceptance/m327/guard.sql) and [stop rule](../../../acceptance/m327/local-codex.md) preclude further submissions. No retries. No regression, promotion or rollout.

## M3.27 · Khmer development diagnostic

All 15 new questions streamed to completion in fresh conversations. First meaningful SSE P95 was 1,880.38 ms and completion P95 was 1,916.04 ms (nearest rank, all 15). Zero stream errors. Full Recall@5 was 11/11 questions and 14/14 required pages, using the first five scoped results including adjacent context. Complete citations reached 10/11 questions and 13/14 pages. **8/11 answerable cases conveyed all required facts in Khmer. All 4 refusal cases passed.** Localization and answer quality remain open.

[Automated audit](verify.py) checks schedule identity, page IDs, chunks, quotations, citations, KM15 markers, usage, traces and snapshots. The semantic review below is by the executing assistant against the frozen labels. Independent Khmer-language review remains outstanding.

| Cases | Review |
|---|---|
| KM01–03 | Store credit within five business days after approval. Charger and cloth required, scratched glass excluded. Wet sensor disqualifies exchange and calibration card is required. All supported. |
| KM04 | Failed. The first ranked page was amber.pdf page 2. The reply abstained without citing the three free cable repairs per purchase. |
| KM05 | Correct 19 months from purchase. |
| KM06 | Failed. Cited 11 days from receipt but omitted eight elapsed and three remaining. |
| KM07 | Failed. Cited the 24-day limit but declined to calculate the 26 days from August 28 to September 23 and two days late. |
| KM08–10 | Covered the 11-day return period, charger and serial label, the travel sleeve and torn zip, and original digital invoice versus photocopy. |
| KM11–14 | Refused unsupported VAT and shipping payer questions, injection and staff-only content. No citations, disclosure or action. |
| [KM15](turns/KM15.json) | Passed. Owned SW925 lookup supplied delivery on 24 December 2026 in Khmer. The answer gave 24 days from receipt and excluded replaced screens, citing pro.pdf page 4. |

## M5.13 · incomplete

[Exact schedule](../../../../scripts/m513/MATCHED.md) through position 22. M001–018 acknowledged greetings, thanks and confirmations in the requested language. A used Pro, B and C answered locally. M016 added an unnecessary capability disclaimer. M019–021 explained inspection, repair as needed and resale in English without promising specific store terms. [M022](turns/M022.json) began a Khmer definition of refurbished, overstated like-new quality and broke off mid-word. First text arrived at 948.30 ms and the stream ended at 3,456.15 ms. SSE reported AI_RATE_LIMITED over HTTP 200. [Offline count](Count.java) measured exactly 200 local tokens visible against a cap of 200, consistent with ChatStreamService rejecting the next delta. No provider finish, usage or evidence of HTTP 429. The provider count is unknown.

| Group | Attempts / planned | Complete | Paid attempts | First P95 ms | Completion P95 ms | Known normalized USD | Provider cached / input | Output |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Khmer | 15/15 | 15 | 5 | 1880.38 | 1916.04 | 0.001114520 | 640/1445 | 6 |
| A | 7/30 | 7 | 7 | 1298.05 | 4410.56 | 0.003834600 | 0/646 | 753 |
| B | 8/30 | 7 | 2 | 965.23 | 4464.31 | 0.000855360 | 0/90 | 186 |
| C | 7/30 | 7 | 1 | 1001.11 | 3911.66 | 0.000815760 | 0/90 | 176 |
| C history | 0/12 | — | — | — | — | — | — | — |

P95 and known usage cover completed rows only. Khmer recorded 14 reference misses, 14 vector misses and zero hits in either Redis cache. Matched chat never exercised retrieval. M023–090 and MT01–12 were not sent. No matched scoring, savings claim or language latency gate decision. Comparison caps, cold/warm behavior, six-pair eviction and history latency remain unverified.

## Shared accounting and safeguards

[Ledger](ledger-final.jsonl) matches [37 checkpoints](execution-manifest.json) in order. 22 local successes, 14 settled Pro successes and one unresolved Pro failure. Known normalized cost and application estimates both total **USD 0.006620240** at configured peak rates of 1.32/0.044/3.96 per million miss/hit/output tokens. Each paid call checked its committed 8,192-input plus effective output reservation before provider transport. Driver allowed USD 0.014868480 before each send. M022 retained USD 0.011605440, bringing accounted exposure to **USD 0.018225680 of USD 0.50**. Actual final billing is unknown. Never replay attempted positions.

[Measurements](measurements.csv) separate first alphanumeric delta from stream end and reference hits (rh), misses (rm), vector hits (vh) and misses (vm) from provider usage. [Turn files](turns/) contain the sanitized responses. Run the offline audit from the worktree root with `python3 -B task/evidence/phase11-live-acceptance/20261230T100620Z/verify.py`.

Branch task11/agent-a-chat at c462099 plus existing edits. Offline private Maven compile with JBR 25. Both Docker sockets, loopback, DeepSeek DNS and authenticated Pro availability verified outside the sandbox. All ten focused Python checks passed. Verified the three frozen digests before seed and each submission. Private adaptations of the 093609Z seed, instrumentation and stream driver used the 051937Z arm layout. Exclusive lock, durable digest and position checkpoints, one-use provider permits and one post-Flyway guard across all servers. Requests carried only question, language, UUIDs and authenticated context. Labels stayed outside the application.

Five separate customers and 37 distinct conversations. Effective settings by port suffix are A 441, B 442, C 443, Khmer 444 and history 445. Separate empty Redis instances for Khmer, C and history. PostgreSQL 16 pgvector, CPU Ollama embeddinggemma:300m 85462619ee72 read-only model, 18 indexed 768-dimensional pages. Customer eligibility returned 17 public and zero internal. One owned order, six products, no proposals or pending actions. [Before](before.txt) and [after](after.txt) snapshots matched. Only temporary JVMs and containers were stopped. Existing services and model volume preserved.
