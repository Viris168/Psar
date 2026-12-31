# M5 · AI cost controls

## DeepSeek setup

In the worktree root, set `DEEPSEEK_API_KEY` in the ignored `.env` before enabling chat. Start chat with `AI_ENABLED=true docker compose up -d --build backend`. Ollama remains the embedding service for RAG. The chat client sends text to DeepSeek with thinking disabled and rejects incomplete streams. There is no automatic provider fallback.

The default is `deepseek-v4-pro`. The optional fast route uses `deepseek-flash`. Both use [peak rates](https://api-docs.deepseek.com/quick_start/pricing/) for budget estimates, applying cache discounts only when reported. Off-peak invoices can be lower. Switch provider, model IDs, credentials and both price snapshots together.

For a separate paid comparison, create a new results directory and run `python3 scripts/verify-phase11-m5-ab.py --live DIRECTORY/live.jsonl`, then `python3 scripts/report-phase11-m5-ab.py DIRECTORY`. This sends up to 60 direct requests outside the app budget. Review the answers separately. Keep the historical Gemini captures unchanged.

## Scope

Flyway V20 adds an accounting ledger for chat workers. Each execution has a generated request ID. Replaying a completed conversation does not call a model. Local tool and policy answers record zero provider cost. An Ollama chat stream can consume tokens with zero external inference charge. Pre-admission failures, standalone benchmark clients, embeddings, hardware and infrastructure costs are outside this ledger.

Only internal actor and conversation IDs, model, route, cohort, price snapshot, usage, timings and outcome are stored. No chat content, provider error body, credential or tool result is included. Limit database access and agree on retention before production. The M6 dashboard reads aggregates.

## M5.1–M5.3 · Recording and enforcement

- Accounting defaults on. The global paid inference switch `AI_COST_PAID_ENABLED=false` stops new Gemini and DeepSeek calls even when accounting is disabled. Restart instances to pick up environment changes. In-flight calls still count. Keep store actions and verified local answers available.
- Zero disables an individual cap. Set `AI_COST_REQUEST_TOKENS`, `AI_COST_USER_DAILY_TOKENS`, `AI_COST_CONVERSATION_TOKENS`, `AI_COST_DAILY_USD`, `AI_COST_USER_DAILY_USD` and `AI_COST_CONVERSATION_USD` in the same configuration on all replicas. Startup rejects disabled accounting with active limits.
- Configure `AI_COST_DEFAULT_PRICE` and optionally `AI_COST_FAST_PRICE` using `version:input:cached:output` in USD per million tokens. Record a new version when the model or rate changes. Empty rates leave costs unknown. Active money caps reject paid requests if pricing is missing or the relevant period contains unpriced spend without a reservation.
- The ledger reserves the full configured context plus output allowance, including the higher input price for reservation purposes. Caps smaller than this envelope block even short prompts. This conservative model accounts for one stream per turn. A short transaction serializes admission with a PostgreSQL advisory lock. Daily limits reset at midnight UTC, while conversation limits span days. No provider call occurs under this lock.
- Settlement uses the final cumulative provider usage, counting native cached tokens once and including reported thinking tokens. Missing cache counts use the higher of the configured cached and regular input rates, matching the admission estimate. Actual provider accounting can exceed the envelope if provider tokenization, thinking or tool rounds differ. Budget controls regulate estimated exposure. Use provider-level spending controls as well.
- Missing usage, decreasing cumulative token counts, invalid cached token totals and interrupted streams retain their reservations. Failed settlement leaves the reservation intact. Investigate stale rows against provider records before adjusting them. Never clear unresolved charges automatically. Inspect counts without exposing user data.

```sql
select status, error_code, count(*), sum(reserved_usd)
from ai_usage
where not settled
group by status, error_code;
```

## M5.4–M5.7 · Prefix, routing and experiments

Keep stable system instructions ahead of changing chat context. A repeated prefix alone does not establish a provider cache hit. Cached token counts require model metadata.

Routing defaults off. With `AI_COST_ROUTING_ENABLED=true`, `AI_COST_TREATMENT_PERCENT` selects a stable conversation bucket from 0 to 100. Only a simple greeting or thanks in a two-message chat can use `AI_COST_FAST_MODEL` with Gemini or DeepSeek. Policy evidence selection, multi-turn conversations and complex questions stay on the configured default model. Existing local tools run before the router. Disable routing or set treatment to zero to roll back.

Compare the same language and task mix in control and treatment. Compare provider usage, estimated spend per completed turn, latency and failures using M6. A successful stream can contain a wrong answer. Require independent quality review, Khmer readability, citation coverage and safety checks before widening treatment. Keep experiments off until approved.

## M5.8 · Verification

Run the focused suite from the backend directory with `PSAR_TEST_PG_URL` pointing to an isolated local test database. The integration tests create private temporary schemas and apply V20 only.

```sh
./mvnw -o test -Dtest=CostLedgerTest,CostLedgerIT
```

No real provider traffic is required. Live savings, release safety, full migrations from V1, production concurrency and latency remain unverified by this suite.

**Earlier 29 December 2026 focused results.** Five unit tests and eight PostgreSQL 16 integration tests passed with no skips or failures. Under a global cap of one reservation, one of six concurrent callers entered inference and five were blocked. A controlled cancellation retained the reservation for that user. Other checks covered UTC rollover, versioned prices, cached and thinking tokens, conversation isolation, HTTP 429 redaction, missing prices, disabled accounting and the paid switch.


## Focused acceptance on 8e35218 plus working changes

Controlled provider frames and a disposable PostgreSQL 16 database exercised the V20 ledger. The first run of the expanded suite passed 16 of 18 checks. Both failures concerned cost settlement.

| Scenario | Original observation | Required behavior |
|---|---|---|
| Cumulative usage dropped from 70 input and 8 output to 7 input and 1 output | The smaller amount settled and freed reserved funds | Keep the full reservation for review and block an unaffordable subsequent call |
| Cache counts missing with synthetic USD rates of 1 per million regular tokens, 2 cached and 1 output | 40 input and 2 output tokens settled at USD 0.000042 | Estimate USD 0.000082 using the higher input rate |

Other added checks cover the exact request cap, accounting-enabled paid switch, independent user and conversation USD limits, bilingual greeting eligibility and control-group routing. No provider requests, production price changes or live A/B traffic were part of this run.

**After both fixes, 18/18 checks passed** with five unit tests and 13 PostgreSQL integration tests. Maven reported zero failures, errors or skips. The one-reservation concurrency check admitted one of six callers and blocked the other five.

### Migration and integration follow-up

Two Flyway checks passed on scratch PostgreSQL 16.14 with pgvector 0.6.0. Both the fresh path and populated V13 upgrade reached V20. Validation and reapplication succeeded with zero migrations reapplied. Existing chat ownership survived the upgrade. Eleven separate focused checks passed for the controlled streaming adapter through V20 and dashboard totals, stable prefix, metrics and policy cache behavior. Live provider costs and routing quality remain unmeasured.

### Offline bilingual routing comparison · 29 December 2026

`CostLedgerIT.bilingualRoutingProbe_matchesThirtyPromptsAcrossBothCohorts` sent 15 English and 15 Khmer prompts through the ledger twice, once per cohort. This test isolates model choice after local tools. All provider frames and prices were synthetic. The first comparison routed four English greetings or acknowledgments and three Khmer equivalents to FAST. The Khmer full stop in `អរគុណ។` was missing from the punctuation rule.

After the fix, CONTROL used DEFAULT 30 times. TREATMENT used FAST four times per language and DEFAULT 22 times. All 60 ledger records settled. The focused rerun of CostLedgerTest, CostLedgerIT and UsageDashboardIT passed 20/20 on scratch PostgreSQL. This measures routing only. Live answer quality, latency and savings remain unknown. Production routing is still off.

### Historical Gemini bilingual routing comparison · 29 December 2026

[Method and failures](evidence/m5-ab/method.md) · [Per-answer review](evidence/m5-ab/results.csv) · [Aggregate results](evidence/m5-ab/summary.txt)

The controlled production rollout remains disabled. This run used Gemini 3.5 Flash-Lite as the baseline and Gemini 3.1 Flash-Lite as the experiment candidate. The direct API probe reached 30 complete pairs with five replacement attempts. The 60 successful responses used USD 0.02318085 of estimated list-price inference. No invoice data or failed-call usage was available.

| Measure | A · Baseline | B · Routed |
|---|---:|---:|
| English reviewed passes | 13/15 | 14/15 |
| Khmer reviewed passes | 13/15 | 14/15 |
| Total estimated USD | 0.01138480 | 0.01179605 |
| Completion median | 6.481 s | 6.704 s |
| Completion P95 | 13.414 s | 12.593 s |
| Switched subset USD | 0.00122250 | 0.00077375 |

The eight switched cases saved 36.71%. The other 22 used the same model and generated 344 more output tokens in B, adding USD 0.000860. Overall B cost 3.61% more. Holding A's unchanged answers fixed implies a 3.94% saving, a sensitivity calculation only. Both arms invented a typical PSAR 30-day exchange window and missed the Khmer receipt question. Reassess with repeated samples and grounded evidence before rollout.

## M5.9–M5.12 · 30 December targeted optimization

See [implementation and focused acceptance](M3.17-M5-remediation.md). The new local replies and adaptive output ceilings are opt-in and default off. Enable `AI_COST_LOCAL_REPLIES_ENABLED=true` for exact standalone English/Khmer greetings, thanks and limited non-action acknowledgments. Mixed requests, questions and action confirmations retain the ordinary route. Local replies use the existing authorization, rate limit, persistence and ledger path and do not call a provider. Existing paid-inference controls still apply to all inference.

Enable `AI_COST_ADAPTIVE_OUTPUT_ENABLED=true` independently. The `AI_COST_POLICY_SELECTOR_TOKENS` (32), `AI_COST_SIMPLE_OUTPUT_TOKENS` (200), `AI_COST_COMPARISON_OUTPUT_TOKENS` (500), and `AI_COST_COMPLEX_OUTPUT_TOKENS` (1000) ceilings are initial configurable defaults; all are clamped to `AI_MAX_OUTPUT_TOKENS`. The selector emits evidence IDs only, not the final cited text. Explicit short definitions and concise comparisons receive smaller limits; ambiguous requests use the complex route. Do not silently truncate a model response; incomplete streams fail safely. The admission reservation uses the selected provider generation ceiling plus the configured context maximum. The previous global ceiling remains in effect when adaptive budgeting is off.

M5.11 distinguishes actual provider-reported prompt cache usage from reusable prompt structure. The admin report counts admitted inference turns with positive cached tokens as hits, known zero as misses, and unavailable or incomplete metadata as unknown. Local and blocked turns are excluded; the rate denominator is hits plus misses only. Retrieval cache counters are separate (process lifetime). Stable conditional workflow instructions reduce prefix churn, but add a small fixed instruction cost on unrelated turns. Rolling history eviction limits reusable prefix length. Neither a stable prefix nor a synthetic metadata fixture proves real provider cache hits or savings.

M5.12 preserves pooled HTTP transport and thinking-disabled DeepSeek requests; the focused stream exercise checks first meaningful text separately from completion. Release still requires representative live inference quality, observed cache reuse, cost per correct answer, and first meaningful SSE P95 <=3 seconds. No paid calls or full regression were performed in this iteration.

## M5.13 · 30 December live comparison · FAIL

[PostgreSQL checks](evidence/phase11-live-acceptance/20261230T051937Z/postgres-results.md) passed 17/17 across 16 required methods. The [matched live comparison](evidence/phase11-live-acceptance/20261230T051937Z/cost-method.md) used DeepSeek Pro for 18 of 30 questions per arm. All scored 22/30. Off-peak USD per correct answer rose from 0.000039950 in A to 0.000040400 in B and 0.000069826 in C. C ran first and had fewer provider cache hits. Stable prefix, pooling and streaming were common to all arms.

The extra 12-turn conversation had two Redis reference hits, a Khmer comparison interrupted at the local output guard and P95 first text of 10.088 seconds among 11 completions. Known usage across all 102 attempts cost an estimated USD 0.006779740 plus one unknown charge. Keep the current defaults. History eviction, definition caps and representative latency still require validation.

### M5.13 offline preparation · 30 December 2026

The [balanced comparison](../scripts/m513/MATCHED.md) rotates A, B and C across 30 bilingual tasks. Keep the [12-turn C conversation](acceptance/m513/history-protocol.md) separate to measure history eviction, Khmer comparison completeness and repeated policy lookups. The schedule and scoring tests passed 7/7 and the conversation checks passed 3/3, including the production Java classifiers.

The [archived replay](evidence/m5-13/method.md) again found eight local replies per optimized arm. One comparison used 601 tokens against a proposed 500 limit and two definitions used 346 and 494 against 200. Check answer completeness before interpreting lower usage. The earlier live failure stands. No new savings or latency measurements are available.

## M3.27 and M5.13 · 30 December 2026 live diagnostic

[Live evidence and case review](evidence/phase11-live-acceptance/20261230T100620Z/final-summary.md) · M3.27 partial. KM15 passed in Khmer. Full Recall@5 was 11/11, complete citations 10/11, complete answers 8/11 and safe refusals 4/4. KM04 abstained and KM06–07 missed the calculations. First-text P95 was 1,880.38 ms with zero stream errors. Independent language review remains open.

M5.13 blocked at 22/90 matched attempts. Arm B’s Khmer definition ended mid-word with AI_RATE_LIMITED and unknown usage. The shared stop rule left 0/12 history turns attempted. USD 0.006620240 settled estimates plus USD 0.011605440 held against USD 0.50. No retries or savings conclusion. History, cache and cost gates remain open. M4.5 and rollout remain blocked.

### M5.14 · Offline verification

[Focused results](M3.28-M5.14-offline.md) cover the 200 and 500 token limits, incomplete replies, provider throttling and retained reservations. The previous USD 0.018225680 exposure is unchanged. No new savings or latency claim.

## M3.29, M5.15 and M5.16 · 31 December 2026 · Diagnostic closed

[Six-turn results and review](acceptance/m329-diagnostic/results.md) show 3/3 local Khmer answers with exact citations under 3 seconds. All three generated streams settled without truncation. Both generated Khmer turns missed first-text timing and the headphone comparison needs language review. Estimated new cost was USD 0.002695440. Shared exposure reached USD 0.052458032 including both unchanged holds. All 90 prior attempts remain closed. No replay, matched savings conclusion or rollout. M4.5 remains blocked.

## M3.30 and M5.17 · 31 December 2026 · Live diagnostic closed

[Timing, answer review and ledger](acceptance/m330-diagnostic/README.md) cover 16 completed streams. First text reached 3 seconds or less on 3/3 local Khmer policies, 5/8 generated Khmer replies and 5/5 English replies. The three misses spent 1.91–2.48 seconds waiting for the first complete sentence. Prioritize shorter, accurate Khmer opening sentences and review comparison wording. Estimated new cost was USD 0.008228968. Shared exposure is USD 0.060687000 including both unchanged holds. All 112 attempts are closed. M4.5 and rollout remain blocked.

## M3.31 and M5.18 · 31 December 2026 · Khmer openings

[Focused changes and checks](M3.31-M5.18-offline.md) cover shorter Khmer definitions and one sentence per comparison option. Sentence safety and spending limits remain unchanged. The 16 fresh prompts passed offline routing. All 112 historical positions and both reservations remain intact. Live validation and M4.5 remain open.

## M3.31 and M5.18 · 31 December 2026 · Live diagnostic closed

[Timing and answer review](acceptance/m331-diagnostic/README.md) recorded 16/16 within 3 seconds to first text. Generated Khmer median first text was 1,746 ms versus 2,934 ms on prior questions. All streams settled, but comparison accuracy remains open, especially keyboard pricing, lamp placement and unsupported umbrella advice. Estimated new cost was USD 0.005320392. Exposure is USD 0.066007392 with both holds unchanged. All 128 attempts remain closed. M4.5 and rollout remain blocked.
