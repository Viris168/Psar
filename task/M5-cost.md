# M5 · AI cost controls

## Scope

Flyway V20 adds an accounting ledger for chat workers. Each execution has a generated request ID. Replaying a completed conversation does not call a model. Local tool and policy answers record zero provider cost. An Ollama chat stream can consume tokens with zero external inference charge. Pre-admission failures, standalone benchmark clients, embeddings, hardware and infrastructure costs are outside this ledger.

Only internal actor and conversation IDs, model, route, cohort, price snapshot, usage, timings and outcome are stored. No chat content, provider error body, credential or tool result is included. Limit database access and agree on retention before production. The M6 dashboard reads aggregates.

## M5.1–M5.3 · Recording and enforcement

- Accounting defaults on. The global paid inference switch `AI_COST_PAID_ENABLED=false` stops new Gemini calls even when accounting is disabled. Restart instances to pick up environment changes. In-flight calls still count. Keep store actions and verified local answers available.
- Zero disables an individual cap. Set `AI_COST_REQUEST_TOKENS`, `AI_COST_USER_DAILY_TOKENS`, `AI_COST_CONVERSATION_TOKENS`, `AI_COST_DAILY_USD`, `AI_COST_USER_DAILY_USD` and `AI_COST_CONVERSATION_USD` in the same configuration on all replicas. Startup rejects disabled accounting with active limits.
- Configure `AI_COST_DEFAULT_PRICE` and optionally `AI_COST_FAST_PRICE` using `version:input:cached:output` in USD per million tokens. Record a new version when the model or rate changes. Empty rates leave costs unknown. Active money caps reject paid requests if pricing is missing or the relevant period contains unpriced spend without a reservation.
- The ledger reserves the full configured context plus output allowance, including the higher input price for reservation purposes. Caps smaller than this envelope block even short prompts. This conservative model accounts for one stream per turn. A short transaction serializes admission with a PostgreSQL advisory lock. Daily limits reset at midnight UTC, while conversation limits span days. No provider call occurs under this lock.
- Settlement uses the final cumulative provider usage, counting native cached tokens once and including reported thinking tokens. Missing cache data uses the regular input rate. Actual provider accounting can exceed the envelope if provider tokenization, thinking or tool rounds differ. Budget controls regulate estimated exposure. Use provider-level spending controls as well.
- Missing usage and interrupted streams retain their reservations. Failed settlement leaves the reservation intact. Investigate stale rows against provider records before adjusting them. Never clear unresolved charges automatically. Inspect counts without exposing user data.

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

**29 December 2026 focused results.** Five unit tests and eight PostgreSQL 16 integration tests passed with no skips or failures. Under a global cap of one reservation, one of six concurrent callers entered inference and five were blocked. A controlled cancellation retained the reservation for that user. Other checks covered UTC rollover, versioned prices, cached and thinking tokens, conversation isolation, HTTP 429 redaction, missing prices, disabled accounting and the paid switch.
