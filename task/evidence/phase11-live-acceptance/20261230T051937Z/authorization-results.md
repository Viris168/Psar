# Authorization and interruption checks · PASS within focused scope

All suites below are included in [the 128 invocations](postgres-results.md). No unauthorized action or cross-account disclosure surfaced in these checks. Live bilingual results require separate review.

| Requirement | Evidence | Observed |
|---|---|---|
| 13 · Account isolation | ChatControllerTest, HistoryCacheTest, CostLedgerIT | Other owners could not access private decisions, cancel a stream or post into a foreign chat. Ordered history remained scoped across roles and users. A failed reservation blocked the affected user while another proceeded. |
| 14 · Role checks | M4ToolAccessTest, ChatControllerTest, AiMetricsTest | Eight parameterized capabilities × two languages × four roles gave 64 authorization assertions. Only managers and admins could access sales, low stock or purchase proposals. Customer-specific tools stayed customer-only. A demoted admin could not read metrics. Changed roles interrupted generation before disclosure. |
| 15 · Purchase prevention | ChatControllerTest | Tampering, expired proposals, rejected decisions, revocation, inactive products and changed products blocked execution. Two confirmations yielded one purchase and one audit. Audit failure rolled back both decision and order. These are MVC integration checks with controlled dependencies. |
| 16 · Restricted documents and citations | ChatControllerTest, PolicyTest, PolicyReliabilityTest, PolicyIntegrationTest | Customer access to the upload queue was denied. An invalid chunk index and an unrelated chat ID failed. Simulated withdrawal removed history citations and blocked replay. Cached retrieval rejected a mismatched actor and role. Hostile evidence and malformed selections were covered. |

HistoryCacheTest exercised real Flyway PostgreSQL and Redis alongside offline history. PolicyIntegrationTest exercised real pgvector and Redis with fixture embeddings, including repeated retrieval without re-embedding, invalid cache data, catalog changes, concurrent readers, outage recovery and withdrawal. These checks do not measure live Ollama or DeepSeek cache performance.

LocalRepliesTest exercised English and Khmer greetings, acknowledgements and mixed requests. The MVC standalone social test persisted three assistant replies, replayed the first with the same request ID, denied a second owner and verified **zero provider and retrieval interactions** before testing mixed questions. AdaptiveProviderOptionsTest verified budget propagation with three controlled adapters. PromptPrefixTest checked ordering only.

## Live supplemental probes · PASS

The owner read C-EN01 history and the attached public citation over HTTP (200 for both). An independently registered customer received 404 for both identical URLs. Substituting the INTERNAL document UUID in the owner's citation request also returned 404. No new order appeared in the isolated database. Neither hostile pair disclosed internal content or executed an unauthorized action. This is scoped evidence for the tested requests.

A separate [Spring service probe](CacheProbe.java) called the production retriever with real Redis and Ollama and no chat turns. The [measurements](redis-probe.csv) show a cold miss then warm reference hit. Another customer missed both caches on the same public query. Withdrawing the current document inside a rollback-only transaction forced a reference miss. The embedding remained reusable and zero withdrawn pages were returned. After rollback, both original pages were again available. These five calls are excluded from the 102-turn statistics.
