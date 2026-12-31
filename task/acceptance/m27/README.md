# M2.7 Business Tools Acceptance

31 December 2026 · `task11/agent-a-chat` · `c462099e1f5d8d0a98258cd2f8dad2d8e14cb785` plus local changes

**Controlled acceptance passed.** The [focused test report](results.md) counts each test once. The existing services satisfied the tested contracts. Changes cover test cases, the [synthetic screen capture](../../../frontend/src/test/m27-screen.json) and documentation.

## Observed results

| Check | Evidence |
|---|---|
| Catalog | English and Khmer results reflected the public product service. Jasmine Rice 5kg appeared at USD 7.50 in stock. Separate tests checked the exclusive USD 10 ceiling, first five by name, SKU lookup, invisible products, a stock correction and a fresh sold-out result. |
| Account | The order list matched five orders including two deliveries, one refund, one cancellation and one pending payment. The member saw 80 points and Monthly membership. A second customer had 10 points and no membership. Cross-owner order reads failed in both directions. Foreign conversation reads and sends returned 404. |
| Offers | The public running offer matched the 10% product promotion applied in checkout. The storefront has no standalone promotions page. The comparison used the public API and the checkout summary. Separate service checks covered member labels, inactive, future and expired offers and private codes. |
| Reports | Manager and admin answers matched SQL in both languages. January had one delivery worth USD 12.50. Jan 31 through Feb 1 had two worth USD 20.50 across Phnom Penh midnight. Dashboard low stock included 2 units against minimums of 2 and 5. |
| Authorization | Anonymous approval access returned 401. Customer and staff attempts at sales, low stock and purchase actions returned 403. Staff and management could not use private customer tools. A different authorized operator could neither see nor decide the owner's proposal. Demotion prevented confirmation. |
| Decisions | Two concurrent confirmations returned one PENDING purchase order for 5 × USD 2.50, one AI_ACTION and unchanged stock of 17 with no new movements. Competing rejection and confirmation agreed on one terminal result. Rejection and expiry at 15 minutes prevented execution. An injected execution audit failure rolled back the real order, items, standard audit and decision. The proposal remained WAITING and retry succeeded once. |
| Retry | Reusing a client message ID kept one proposal. Reload returned the same private queue. Discarding a successful confirmation response and retrying produced one order and one execution audit. The stream and history did not disclose the unit cost. |
| AI disabled | One checkout end-to-end test, six payment simulation checks and seven webhook checks passed with fake payment processing. |

## Evidence boundaries

Spring MockMvc exercised authentication, the actual controllers, SSE and PostgreSQL 16.16 with pgvector and Flyway V1–V20 in isolated Docker services. The chat provider was a test double with zero interactions. Service-only tests used disabled AI or fixture configuration. RAG and paid inference stayed off. The offline controller subset used mocked dependencies.

The [React comparisons](../../../frontend/src/test/M27Screens.test.tsx) rendered production components in jsdom with API responses captured alongside the chat replies from the same synthetic accounts. The [earlier Chromium walkthrough](../../M4-verification.md#additional-checks-with-local-services) covered authenticated tabs, reload and a dropped HTTP response. This run used concurrent database transactions and HTTP retries. It did not repeat that browser session or measure live model performance.

## Reproduction

Use a credential-free test environment, the Maven cache and Docker Testcontainers. Run from the repository root. The optional export below writes a fresh synthetic capture to a temporary directory. Compare it with the saved fixture or substitute it in a disposable frontend copy. IDs and timestamps change per run.

```sh
capture=$(mktemp -d)
export AI_ENABLED=false AI_RAG_ENABLED=false AI_COST_PAID_ENABLED=false
export AI_PROVIDER=ollama OLLAMA_BASE_URL=http://127.0.0.1:1
(
  cd backend
  ./mvnw -o test -Dspring.test.context.cache.maxSize=2 -Dm27.screens="$capture/screens.json" \
    -Dtest=CatalogSearchIntegrationTest,CustomerBusinessToolsTest,M2DeliveryTest,M27ManagerToolsTest,M4PurchaseRaceIT,M27ScreenIntegrationTest
  ./mvnw -o test -Dapp.ai.enabled=false \
    -Dtest=CheckoutOrderEndToEndTest,PaymentSimulationControllerTest,PaymentWebhookControllerTest
)
(
  cd frontend
  npm test -- M27Screens.test.tsx ChatPage.test.tsx PurchaseApprovalsPage.test.tsx DashboardPage.test.tsx CheckoutPage.test.tsx
  npm run lint -- src/test/M27Screens.test.tsx
  ./node_modules/.bin/tsc --noEmit -p tsconfig.app.json
)
```

## Safeguards

Read-only [diagnostic reconciliation](../m331-diagnostic/README.md#accounting-and-safeguards) preserved all 128 closed attempts. USD 0.039533472 settled estimates plus USD 0.011605440 for M022 and USD 0.014868480 for M514-038 remain **USD 0.066007392**. No paid calls, shared database resets, diagnostic retries, full regression or rollout. M3.32+ Khmer improvements remain deferred. **M4.5 remains blocked.**
