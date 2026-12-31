# M4.5 readiness and rollout controls

31 December 2026 · `task11/agent-a-chat` · `c462099e1f5d8d0a98258cd2f8dad2d8e14cb785` plus working changes

**Release decision: hold.** The controlled tests below remove infrastructure uncertainty. The [independent evaluation](../../evidence/phase11-live-acceptance/20261230T051937Z/final-summary.md) still misses the 95% threshold for correct answers (8/11 English, 6/11 Khmer), complete recall (9/11, 8/11) and citations (8/11, 7/11). [Later timing diagnostics](../m331-diagnostic/README.md) do not replace that evaluation.

## Restart controls

The switches below are implemented in the backend and Compose. Both pauses default to false to preserve existing installations. The master AI switch defaults to off. No running installation was changed.

| Test mode | AI_ENABLED | AI_CUSTOMER_CHAT_PAUSED | AI_PURCHASE_PROPOSALS_PAUSED |
|---|---|---|---|
| Store only | false | Either | Either |
| Internal chat with business reads | true | true | true |
| Customer and internal reads | true | false | true |
| Existing role-authorized proposal flow | true | false | false |

Set the desired values together before restarting the backend. Pausing customer chat denies conversation creation and new messages, including sends on an existing conversation. Owners can still access history. The pause leaves consent and deletion endpoints alone. Pausing proposals stops new drafts, choice lists, waiting lists, confirmations and rejections. History hides actionable proposal details. Stored decisions and existing expiry times remain intact. Neither flag grants a role. These are backend controls. The frontend can still show controls that receive HTTP 403.

When rolling back, pause the affected capability or disable AI, then inspect pending actions, committed purchase orders, execution audits and stock movements before restoring access. Keep memory deletion processing available. Never resubmit an unknown purchase as a new proposal. Reconcile the original action ID first.

## Controlled evidence

Tests ran from isolated copies of the backend with synthetic accounts, no provider credentials, paid inference disabled and no shared database reset. Standard integration fixtures used pgvector PostgreSQL 16, Redis 7 and RabbitMQ 4 where applicable. The only real model used was the locally cached Ollama embedding model with the original volume mounted read-only and cloud features disabled.

- The M0 checks passed clean and populated V13 migration through V20, JSONB conversion, vector dimension enforcement, AI-off startup, fixtures and RabbitMQ bindings. Data-handling decisions remain subject to approval.
- Redis expiry, eviction, a 2.5-second pause, authorized history fallback, competing session writes and recovery passed. RabbitMQ stop and restart, duplicate delivery, deletion while offline, stale replay and model separation passed. The episode worker used controlled vectors.
- Local `embeddinggemma:300m` (`85462619ee72`) separated the bilingual episode fixture at the unchanged 0.75 threshold. Maximum unrelated similarity was 0.40876 and related similarity was 0.83582. This small calibration does not measure policy-answer quality or authorize storing personal history.
- Policy publication, retry, replacement and withdrawal passed with synthetic embeddings. Controller tests exercised mixed order and policy failures, cancellation, retry, cross-language history, consent and deletion.
- An initial authorization test used a random UUID as a missing SKU. A run of digits triggered the sensitive-input filter. The test now uses a deterministic missing SKU and leaves the filter intact.

## Focused results

**203 distinct tests passed** across 159 backend and 44 frontend cases. The table includes repeated checks across configurations. Repeated suites count once in the total. No failures or skips remained after correcting the missing-SKU fixture.

| Run | Passed | Suites |
|---|---:|---|
| Infrastructure and memory | 36 | PsarApplicationTests, PolicyIntegrationTest, EpisodeDeliveryTest, MemoryTest, M4CacheTimeoutTest, SessionRedisTest, AiFixturesTest, AiConfigTest, AiMigrationTest, AiContractTest, HistoryCacheTest, OutboxRelayTest |
| Local embedding calibration | 1 | EpisodeCalibrationIT |
| Controlled recovery and policy checks | 67 | ChatLimitsTest, PolicyReliabilityTest, ChatControllerTest, BoundedToolCallingManagerTest, ProviderGuardTest |
| Access stages and purchase verification | 66 | PsarApplicationTests, CustomerReadOnlyTest, RolloutPauseTest, AiConfigTest, M4PurchaseRaceIT, ChatControllerTest, M27ScreenIntegrationTest |
| Store with unreachable AI endpoint | 45 | PaymentSimulationControllerTest, PaymentWebhookControllerTest, AdminSalesReportControllerTest, AdminOrderControllerTest, CheckoutOrderEndToEndTest, DashboardLowStockTest |
| Store with AI disabled | 45 | PaymentSimulationControllerTest, PaymentWebhookControllerTest, AdminSalesReportControllerTest, AdminOrderControllerTest, CheckoutOrderEndToEndTest, DashboardLowStockTest |
| Frontend | 44 | Chat fixtures, chat page, purchase approvals, checkout, KHQR panel, staff order list and detail, dashboard |

The infrastructure, calibration, recovery and frontend runs preceded the pause switch changes. The access stages and both store runs used the final source. With both pauses on, manager sales remained available while customer sends and purchase decisions returned 403. With only purchases paused, an injected provider failure left points available. A retry after recovery and replay produced one saved reply. Both pauses off passed the role, screen, audit and concurrency checks.

The store runs used separate Testcontainers databases. One used AI enabled with the local Ollama URL set to an unreachable loopback port and proposals paused. The other used AI disabled. Both passed checkout, simulated payments, webhooks, staff orders, sales and low stock. No live rollback was attempted.

## Remaining release requirements

The full [M4.5 gate](../../task11.md#m4-verification) still requires M0–M3 sign-off, fresh independent bilingual quality and representative load results, integrated desktop and mobile walkthroughs, a same-environment rollback rehearsal and full regression. Separate Spring contexts and controlled faults do not prove restart recovery on a deployed candidate. Existing diagnostic positions remain closed. No paid run, production rollout or deployment was performed.
