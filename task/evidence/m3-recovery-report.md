# M3 recovery and browser checks · 2026-12-29

The [acceptance report](../PSAR-Phase-11-M3-Final-Acceptance.md) identifies the worktree, run configuration and remaining gates. All accounts, transactions, PDFs and prompts were synthetic. Only the isolated M3 services were interrupted.

## Live service checks

| Scenario | Observation |
|---|---|
| Broker outage | Stopped m3finalmq before browser upload. PostgreSQL recorded PROCESSING, non-current and outbox PENDING. After restart the event became SENT and version 1 became READY with two chunks. |
| Embedding outage | Stopped psarm3live-ollama-1 before replacing the PDF. Observed version 2 with zero chunks after three failures, then FAILED after four. Version 1 stayed current with two chunks. The document quorum queue uses shop.dlx and q.dead-letter received the event. |
| Cold start and retry | The first admin retry after restart exhausted the original five-second embedding timeout during model loading. After warm-up the next browser retry published version 2 with exactly two chunks and retired version 1. The browser server was running the original timeout throughout. |
| Dead-letter replay | Read a failed event from q.dead-letter and republished its body twice with publisher confirms to shop.events using document.uploaded. Retained the dead letter. Both versions still had two chunks each and only version 2 was current. Withdrew through the UI and repeated twice. Both versions stayed withdrawn and non-current. |
| Redis loss | Stopped m3finalredis. All 12 authenticated catalog and reload cases passed. Restarted and verified PONG. |
| Source authorization | Six synthetic replies carried citations. After withdrawal the owner, admin and staff each received 404 for the saved customer citation, a substituted version and a nonexistent chunk. These nine denials combine withdrawal and authorization. Separate controller tests exercise ownership. No pending actions were present. |
| Gemini | Preflight succeeded. Both live benchmark processes later reported HTTP 429. A concurrent SSE turn ended in AI_UNAVAILABLE after 41.234 s. It had no text or citation. No new live requests were initiated after quota failure. |

## Automated checks and limits

- PolicyIntegrationTest uses disposable PG16 with pgvector and controlled embeddings. It checks competing claims, duplicate delivery, partial publication, invalid vectors, model mismatch, expired lease, superseded replacement, restricted audience and withdrawal. Live embedding failure and retry were checked separately above.
- OutboxRelayTest exercises broker loss, negative acknowledgements, poison delivery, dead lettering and idempotent replay. HistoryCacheTest, SessionRedisTest and EpisodeDeliveryTest cover cache fallback, racing updates, scope and consent revocation.
- ChatControllerTest exercises disabled RAG with catalog reads, mixed order and policy routing, ownership, unauthorized operations, timeout, cancellation, retries, revocation and provider failure. ChatProviderConfigTest uses a loopback HTTP fault server to verify one SDK request and no emitted text for each of 429 and 503. These are controlled failures. No live provider retry was used to verify the new settings.
- CheckoutOrderEndToEndTest passed again with AI and RAG enabled, the chat and embedding provider pointed at stopped Ollama and the Redis and broker ports offline. Messaging was disabled. The test uses real JWTs, COD and simulated KHQR expiry. Reproduce against isolated Testcontainers with the local AI services stopped using the command below. Conflict resolution, hostile instructions and injection resistance still need live Gemini review. Rejecting invalid passage numbers alone does not prove those properties.

## Real browser

Chrome 156.0.8078.79 ran against Vite on localhost port 5173 and Spring on loopback port 8080. The project Playwright script used real HTTP and SSE. The synthetic users needed both users and user_profiles rows. After adding missing profiles, customer, admin and staff each passed both languages at 375×812 and 1440×900, including a catalog turn, saved history, layout overflow check, logout and protected-route redirect.

The controls run used a two-page laptop policy. The English customer and Khmer staff opened both genuine Gemini-selected citations, verified the seven-day deadline and unopened-box condition, refreshed authentication on reload and logged out in the same tab. The excerpts themselves are English. The first two stop/retry attempts failed during Ollama timeouts. The next run observed DELETE 204, a completed second attempt, both source dialogs and refresh. The customer enabled memory, saved Lenovo, reopened the panel, changed to Dell, verified persistence, forgot the preference and revoked consent. Admin upload, replacement, retry and withdrawal are recorded above.

The UI timings to two visible citation buttons were 7410 ms for English and 848 ms for Khmer. These are separate from [first SSE text](m3-sse.csv). The role and viewport matrix used catalog turns. Grounded citations were checked on desktop only. Browser checks predate the final code changes and require a final live rerun.


## Checkout isolation command

```sh
cd backend
./mvnw -B test -Dtest=CheckoutOrderEndToEndTest -Dapp.ai.enabled=true -Dapp.ai.rag.enabled=true -Dapp.ai.provider=ollama -Dapp.ai.chat-model=offline -Dapp.ai.ollama-base-url=http://127.0.0.1:11434 -Dapp.ai.embedding-model=embeddinggemma:300m -Dapp.ai.memory.redis-enabled=true -Dapp.ai.memory.redis-port=56383 -Dspring.rabbitmq.port=55683
```
