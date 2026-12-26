# PSAR Phase 11 · M1 acceptance and M2 delivery plan

[Milestones](PSAR-Phase-11-Milestones.md) · [Engineering contracts](task11.md) · [Architecture](../phase-11-architecture.md)

## Current position

The implementation lives on `task11/agent-a-chat`. The main worktree carries the plan. M1 remains open until the live checks pass. The catalog command is the first read-only M2 feature. Other M2 services and purchase decisions are pending.

| Check | Evidence so far | What closes it |
|---|---|---|
| M1.1–M1.3, M1.6, M1.8 | Offline chat, recovery, preference and workflow tests pass | Keep passing on the integrated branch |
| M1.4–M1.5 | Miss, role change, invalid snapshots, session transitions and unavailable Redis tested offline | Redis 7 and PostgreSQL 16 pass expiry, eviction, interruption, recovery and competing writes |
| M1.7 | PostgreSQL lifecycle SQL tested with a substitute vector column | Real pgvector isolates the closer foreign match. The selected embedding model passes the bilingual fixture check |
| M1.9 | Consent and delayed delivery tested offline | With RabbitMQ stopped, forget saved data. Restart and redeliver twice. No vector or preference returns |
| M2.1 | English and Khmer HTTP tests pass with a mocked storefront | A database-backed test verifies visibility, stock status, price and hidden cost |

### Run the live checks

On the chat branch, use a Docker-enabled runner, JDK 21 or newer and an Ollama server with a loaded 768-dimensional model. Export `AI_EPISODE_MODEL`, `OLLAMA_BASE_URL` and the candidate `AI_MIN_SIMILARITY` (default 0.75) in the shell. Run from the repository root.

```sh
./scripts/verify-phase11-m1.sh
```

The first stage starts disposable PostgreSQL, Redis and RabbitMQ containers. The second stage calls Ollama with synthetic samples only. It checks that the configured threshold exceeds the largest unrelated similarity and is at most the related-topic similarity. If the scores overlap, review the model and fixtures before changing the threshold. Record the commit, model tag, scores and test reports in the milestone log. This small fixture check does not establish production retrieval quality.

The separate M2.1 database comparison runs from `backend` with `./mvnw test -Dtest=CatalogSearchIntegrationTest`. The latest local run could not start containers because the Docker socket was inaccessible. No embedding model was configured. Keep personal memory off by default until storage, retention and external processing have been approved.

## M2 sequence

The estimates below assume one developer and working test infrastructure. Work on independent read adapters can continue while M1 acceptance is pending. Integrate from the verified chat revision so that the tools branch includes migrations V15–V18 and the current stream contracts.

| Step | Owner | Estimate | Work and acceptance |
|---|---|---|---|
| M2.1 · Storefront search | A + B | 1 day | Verify explicit search against the real storefront and add category, availability and price filters. Compare results with the product page. Keep private fields and stale prices out of memory. |
| M2.2 · Promotions and routing | B | 1 day | Use `PublicPromotionService.listRunning`. Map supported natural-language requests to bounded, server-approved reads. Ask for clarification on ambiguous products. No inactive promotion or invented discount. |
| M2.3 · Customer account | B | 2 days | Use `OrderService.listMine/getMine`, `PointsService.myPoints` and `MySubscriptionService.me`. Derive the user from authentication. Test two owners, expired membership, unknown orders, role changes and restricted fields. |
| M2.4 · Operations and reporting | B | 1 day | Restrict `StockService.lowStock` and `SalesReportService.sales` to managers and admins. Confirm the Task 10 fixtures show USD 12.50 for January and USD 20.50 for Jan 31 through Feb 1, 2024 in Phnom Penh. |
| M2.5 · Purchase proposal | B + C | 2 days | Resolve public IDs and quantities. Store one immutable WAITING proposal per turn for 15 minutes. Collect costs only in the private review form. A chat reply saying yes cannot execute an order. |
| M2.6 · Decisions and audit | B | 2 days | Lock and revalidate ownership, role, expiry, supplier and products. Commit `PurchaseOrderService.create`, decision and AI_ACTION together. Verify two confirmations create one PENDING order and zero stock movements. Test rejection, expiry, audit rollback and confirmation races. |
| M2.7 · Integrated demo | Lead + A/B/C | 1 day | Run the role matrix and bilingual demo, repeat after disconnect and retry, and verify checkout and payments still work with AI disabled. Capture evidence before marking M2 complete. |

## First demo

1. Sign in with a synthetic account in an AI-enabled test deployment. Send `Find products rice` or `ស្វែងរកទំនិញ អង្ករ`. Compare the first five matching public products, sorted by name, with the storefront.
2. Search for `Search products DRK-COCONUT-500` with the sample catalog installed. Confirm an unknown SKU receives an empty-result message. The supported search terms are product names and SKUs.
3. Replay the original client message ID. Verify the original answer returns once. Send a **new** request after a price or stock change and verify a fresh lookup.
4. In a separate conversation, opt in and send `remember brand Lenovo`. Ask for Dell only today, then open a new chat. The saved preference remains Lenovo. Public search commands do not create saved preferences or episodes.

**Scope boundary.** Explicit catalog searches use the public storefront service directly. They do not turn general chat into a catalog agent. Long-term episodes remain limited to the approved laptop topics. Adding more saved categories requires corresponding consent text and deletion tests. M3 owns policy citations and the full chat interface.
