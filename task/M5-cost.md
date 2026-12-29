# M5 · AI cost controls

## Scope

Flyway V20 adds an accounting ledger for chat workers. Each execution has a generated request ID. Replaying a completed conversation does not call a model. Local tool and policy answers record zero provider cost. An Ollama chat stream can consume tokens with zero external inference charge. Pre-admission failures, standalone benchmark clients, embeddings, hardware and infrastructure costs are outside this ledger.

Only internal actor and conversation IDs, model, route, cohort, price snapshot, usage, timings and outcome are stored. No chat content, provider error body, credential or tool result is included. Limit database access and agree on retention before production. The M6 dashboard reads aggregates.

## M5.1–M5.3 · Recording and enforcement

- Accounting defaults on. The global paid inference switch `AI_COST_PAID_ENABLED=false` stops new Gemini calls even when accounting is disabled. Restart instances to pick up environment changes. In-flight calls still count. Keep store actions and verified local answers available.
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

Routing defaults off. With `AI_COST_ROUTING_ENABLED=true`, `AI_COST_TREATMENT_PERCENT` selects a stable conversation bucket from 0 to 100. Only a simple greeting or thanks in a two-message chat can use `AI_COST_FAST_MODEL` with Gemini. Policy evidence selection, multi-turn conversations and complex questions stay on the configured default model. Existing local tools run before the router. Disable routing or set treatment to zero to roll back.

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
