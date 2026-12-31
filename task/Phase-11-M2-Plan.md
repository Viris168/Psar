# PSAR Phase 11 · M1 acceptance and M2 delivery plan

[Milestones](PSAR-Phase-11-Milestones.md) · [Engineering contracts](task11.md) · [Architecture](../phase-11-architecture.md)

## Current position

The implementation lives on `task11/agent-a-chat`. The main worktree carries the plan. M1 remains open until the live checks pass. M2.1–M2.6 are implemented on the chat branch. [M2.7 passed controlled acceptance](acceptance/m27/README.md) on 31 December 2026. M4.5 remains blocked.

| Check | Evidence so far | What closes it |
|---|---|---|
| M1.1–M1.3, M1.6, M1.8 | Offline chat, recovery, preference and workflow tests pass | Keep passing on the integrated branch |
| M1.4–M1.5 | Miss, role change, invalid snapshots, session transitions and unavailable Redis tested offline | Redis 7 and PostgreSQL 16 pass expiry, eviction, interruption, recovery and competing writes |
| M1.7 | PostgreSQL lifecycle SQL tested with a substitute vector column | Real pgvector isolates the closer foreign match. The selected embedding model passes the bilingual fixture check |
| M1.9 | Consent and delayed delivery tested offline | With RabbitMQ stopped, forget saved data. Restart and redeliver twice. No vector or preference returns |
| M2.1 | English and Khmer HTTP tests pass with a mocked storefront | A database-backed test verifies visibility, stock status, price and hidden cost |
| M2.2–M2.4 | Bilingual routing and role checks tested with service doubles. PostgreSQL 16 returned USD 12.50 and 20.50 using the Task 10 report SQL and synthetic midnight deliveries | Verify the running services against the fixtures |
| M2.5–M2.6 | H2 with mocked purchase and audit services passed concurrent confirm, confirm versus reject, expiry, demotion, tampering and rollback. UI tests cover draft creation, private confirmation and rejection | Verify the real order, execution audit and unchanged inventory in PostgreSQL |
| M2.7 | [Focused results](acceptance/m27/results.md) cover the demo below, including real services and React screen comparisons | Passed under controlled conditions |

### Run the live checks

On the chat branch, use a Docker-enabled runner, JDK 21 or newer and an Ollama server with a loaded 768-dimensional model. Export `AI_EPISODE_MODEL`, `OLLAMA_BASE_URL` and the candidate `AI_MIN_SIMILARITY` (default 0.75) in the shell. Run from the repository root.

```sh
./scripts/verify-phase11-m1.sh
```

The first stage starts disposable PostgreSQL, Redis and RabbitMQ containers. The second stage calls Ollama with synthetic samples only. It checks that the configured threshold exceeds the largest unrelated similarity and is at most the related-topic similarity. If the scores overlap, review the model and fixtures before changing the threshold. Record the commit, model tag, scores and test reports in the milestone log. This small fixture check does not establish production retrieval quality.

From `backend`, run `./mvnw test -Dtest=CatalogSearchIntegrationTest,AiFixturesTest,M2DeliveryTest`. On December 27, 2026 all three stopped at container startup because Docker socket access was denied. No service assertions ran. No embedding model was configured at that time. On 31 December, [isolated Docker tests and local embedding calibration passed](acceptance/m45-readiness/README.md). Keep personal memory off by default until storage, retention and external processing have been approved.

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

## M2.7 acceptance demo

[Acceptance evidence](acceptance/m27/README.md) includes the earlier two-tab browser test and the 31 December Docker, HTTP and rendered component checks. The December 27 Docker limitation above no longer applies to these M2 checks.

1. As a customer, compare `find rice in stock under $10`, `promotions`, `my orders`, `ពិន្ទុរបស់ខ្ញុំ` and `my membership` against their source pages. Try a second customer's order ID and verify no details appear. Check that staff cannot read sales or create proposals.
2. As a manager, compare `ស្តុកទាប` and `sales 2024-01-31 to 2024-02-01` with inventory and Task 10. Repeat with an admin.
3. Open `/admin/purchase-approvals`. Select a supplier, product and quantity 5. Prepare a proposal and reload. Verify the same draft remains visible only to its creator. Confirm from two tabs with unit cost 2.50. Check for one PENDING order totaling USD 12.50, one AI_ACTION and no change in inventory. Repeat with rejection and a disconnected client. Check transcript and stream for leaked costs.
4. The AI-disabled Docker run passed one checkout flow and all 13 payment controller tests. From `backend`, run `./mvnw test -Dapp.ai.enabled=false -Dtest=CheckoutOrderEndToEndTest,PaymentSimulationControllerTest,PaymentWebhookControllerTest`. Attach the revision and test reports to the milestone log before sign-off.

**Scope boundary.** Explicit catalog searches use the public storefront service directly. They do not turn general chat into a catalog agent. Long-term episodes remain limited to the approved laptop topics. Adding more saved categories requires corresponding consent text and deletion tests. M3 owns policy citations and the full chat interface.
