# Task 11 — Phase 11: AI chatbot, tools & document search (3 agents in parallel)

A customer asks in Khmer whether their order has shipped. The answer streams into the storefront
and remains in their conversation after a reload. They ask about returns and get an answer with
a reference to the shop's policy. A manager checks low stock and reviews a proposed purchase order.
Only an explicit confirmation creates the order. Stock stays unchanged until receiving.

Read first: [CLAUDE.md](../CLAUDE.md) (AI, Modules, Frontend, Testing), [PRD.md](../PRD.md)
§2.1, §3.13–3.14 and week 24, [architecture.md](../architecture.md) §5–8,
[Task 9](task9.md) (outbox and recovery) and [Task 10](task10.md) (report definitions).

**Scope:** P1 signed-in chat in the storefront and admin panel, conversation history, role-based
tools, confirmed purchase order creation and retrieval-augmented generation (RAG) from admin PDFs.
Leave receiving, cancellation, refunds, payment changes and direct stock adjustments outside chat.
Keep checkout and the dashboard usable with AI disabled.

---

## Milestone plan

Week 24 was the original chatbot target. Use the [revised estimates](PSAR-Phase-11-Milestones.md#delivery-calendar) for the expanded memory and hybrid retrieval scope.

| Milestone | Owner | Exit check |
|---|---|---|
| M0 — Shared contracts | Lead | Fresh and V13 databases migrate. All three agents can run the same fixtures with fake chat and embedding providers, without credentials. |
| M1.1–M1.3 — Streaming chat and recovery | A | English and Khmer replies stream, survive reload and stay private to the conversation owner. A failed stream can be retried safely. |
| M1.4–M1.9 — Five memory layers | A + lead | Redis loss preserves history. Recall is opt-in, scoped and erasable. Approved workflows can roll back. |
| M2 — Tools and confirmations | B | Answers match existing services. Unauthorized calls fail. Two simultaneous confirmations create one purchase order and one AI_ACTION execution record. |
| M3.1–M3.13 — Hybrid retrieval and chat UI | C + lead | Both languages pass retrieval and citation checks. Both interfaces enforce ownership. Partial versions stay hidden. |
| M4 — Integration and demo | Lead + A/B/C | Complete the bilingual walkthrough with real application services, test isolation and recovery, run regressions and document rollout. |
| M5 — Cost management | B | Reserve budgets before inference and reconcile model usage against versioned prices. |
| M6 — Observability | C | Verify admin-only metrics, error and cost alerts, and cache counters. |

M1–M3 start in parallel after M0. Integrate **A → B → C**. M4.1–M4.4 may proceed independently. M4.5 requires all three to pass.

## How the work is split

| | Agent A — Chat | Agent B — Tools | Agent C — Documents and UI |
|---|---|---|---|
| Branch | `task11/agent-a-chat` | `task11/agent-b-tools` | `task11/agent-c-rag-ui` |
| Worktree | `../psar-task11-a` | `../psar-task11-b` | `../psar-task11-c` |
| Builds | Spring AI, SSE, memory manager, extraction and recovery | Role checks, service adapters, proposals, decisions and audit | PDF upload, indexing, retrieval, React chat and document management |
| Starts from | Fake tools and retriever | Authenticated actor and tool contracts | Mock streams, action examples and embedding fixtures |

## Permissions and data rules

| Role | Questions and reads | Actions |
|---|---|---|
| Anonymous | No chat or history | None |
| CUSTOMER | Public products, active promotions, published policies, own orders and status, points and subscription | None |
| STAFF | Public products, active promotions and published policies | None |
| MANAGER | Public questions, low stock and sales summaries | Propose, confirm or reject own purchase orders |
| ADMIN | Same reads as MANAGER | Same order actions plus PDF upload and document management |

The PRD permits STAFF questions without naming tools. M0 should review the proposed public-read
scope above. No role can open someone else's chat or approve their proposal.

- Derive identity from the authenticated request. Recheck current role and ownership at each tool
  invocation, history read and decision. Never accept a user ID or role from the model.
- Scope memory, retrieval and caches to the current actor and audience. Recheck permissions when
  resuming after a role change. Keep restricted history out of later model context and responses.
- Treat PDFs and model output as untrusted text. A quoted instruction cannot authorize a tool,
  change identity or confirm a proposal. Render text safely and restrict links to approved sources.
- Send only the fields needed to answer. Exclude passwords, tokens, payment data, supplier costs,
  private addresses and raw tool payloads from model context, chat history, telemetry and errors.
- Use public UUIDs in APIs, existing page envelopes, maximum page size 100 and standard ErrorResponse.
  Test 401 for anonymous calls, 403 for disallowed roles and 404 for another user's resource.

## Step 0 — shared contract (lead, local main)

1. Check the current Spring Boot version and the Phase 11 dependency notes in backend/pom.xml.
   Pin compatible Spring AI dependencies. Define backend-only Gemini chat and embedding configuration,
   optional local Ollama settings, timeouts, token limits and an off switch. Use fakes in CI.
2. Reserve V14 if still available. Flyway owns schema changes. Verify pgvector availability and
   confirm the embedding dimension before creating the vector column. Architecture suggests 768.
   Disable competing schema creation. Test empty install, V13 upgrade and Hibernate validation.
3. Define conversation ownership, message ordering, request deduplication and terminal states.
   Include pending actions, document versions, visibility and stable chunk IDs. Index history by
   owner and conversation. Keep one authoritative message history for UI and bounded model memory.
4. Publish Java interfaces for authenticated tool calls, proposal summaries, retrieval and citations.
   Define how asynchronous work carries the actor and how fresh permissions are checked. Register
   the document event, queue binding and retry contract with Phase 9 messaging.
5. Provide fake providers, sample PDFs, typed frontend events and a runnable stream fixture.
   Keep test doubles out of production. Agree on the public and internal document audiences,
   action expiry, upload limits, retention and provider data handling before branching.

### M0.1–M0.3 implementation notes

- **M0.1 — Dependencies and settings.** Spring Boot 3.5.7, Java 21, Spring AI BOM 1.1.8
  and PDFBox 3.0.8. The backend imports the chat client, Gemini chat and text embeddings,
  Ollama and pgvector modules directly. Provider beans and request enforcement belong to later
  work. No provider starts automatically. See [environment settings](../.env.example).
- Keep AI_ENABLED=false by default. For provider wiring, set AI_PROVIDER to gemini
  or ollama and supply AI_CHAT_MODEL and AI_EMBEDDING_MODEL. Gemini requires GEMINI_API_KEY.
  The Compose backend uses OLLAMA_CONTAINER_URL (default http://ollama:11434). The host benchmark uses OLLAMA_BASE_URL.
  Default limits are 45 seconds, 4,000 input characters, 1,024 output tokens, four tool rounds
  and 20 requests per minute. See M1.2 for enforcement on the chat branch.
- **M0.2 — Database.** [V14](../backend/src/main/resources/db/migration/V14__ai_chatbot.sql)
  requires PostgreSQL with the vector extension available even when AI is off. Flyway creates the
  extension. In managed environments provision it first if the migration role lacks permission.
  Keep vector-store schema initialization off. Use chat_messages for JDBC memory.
- Use the same client_message_id for the user message, assistant reply and proposal. Retries
  update the existing reply. Store at most one purchase proposal per turn. Only a confirmed
  action can reference a purchase order. The decision service must lock and verify the action.
- The embedding contract is 768 dimensions. Configure provider output accordingly and validate
  the returned shape before writing. Reindex on model changes. Supply documentId (version UUID)
  and chunkIndex (zero-based integer) in vector metadata. Keep page numbers for citations.
  Publish a new version by switching is_current in one transaction after indexing succeeds.
  Filter on current, READY, audience and embedding model before exposing any excerpts.
- **M0.3 — Packages.** Under com.psar.ai, config holds validated settings, event is reserved
  for ingestion events, and service has chat, memory, tool, action and rag packages. Reuse the
  existing controller, dto/request, dto/response, entity, mapper and repository packages.
- Focused checks from backend: `./mvnw test -Dtest=AiConfigTest,AiMigrationTest,PsarApplicationTests`.
  The migration tests use disposable pgvector containers. No live provider credentials are needed.

### M0 API contract

Paths are relative to `/api`. Controllers and runtime enforcement ship in M1–M3.

| Method and path | Contract |
|---|---|
| POST /chat/conversations | Create an owned conversation. Return its public UUID. |
| GET /chat/conversations | Page the caller's conversations, most recently updated first. |
| GET /chat/conversations/{id}/messages | Page visible messages in stable order with citations and current proposal status. |
| POST /chat/conversations/{id}/messages | Accept clientMessageId, text and language (en or km). Stream the answer as text/event-stream. |
| DELETE /chat/conversations/{id}/messages/{clientMessageId}/stream | Cancel the caller’s active stream on this server. Return 204 or 404 for an unknown or unowned stream. |
| POST /chat/actions/{id}/confirm | Explicit authenticated decision on a reviewed proposal. Return its status and purchase order number. |
| POST /chat/actions/{id}/reject | Reject a waiting proposal. Never create an order. |
| GET /chat/conversations/{id}/messages/{messageId}/citations/{chunkIndex}?documentId={versionUuid} | M3.9 source view. Require a saved citation on the owned message and current document access. |
| POST /admin/ai/documents | ADMIN multipart PDF upload with audience. Return 202 and document UUID. |
| POST /admin/ai/documents/{documentId}/replace | M3 ADMIN upload against a current version. Reuse its logical key and audience. Return 202 with a new UUID. Reject a stale base version. |
| POST /admin/ai/documents/{documentId}/withdraw | M3 ADMIN operation. Remove current eligibility immediately and invalidate queued replacements. Repeated withdrawal has no additional effect. |
| POST /admin/ai/documents/{documentId}/retry | M3 ADMIN retry of a failed, eligible version. Requeue its existing indexing ID once and return 202. |
| GET /admin/ai/documents | ADMIN paginated list with processing state, version and safe error details. |

Use authenticated fetch for streaming POSTs. Validate before opening the stream. Each event carries
a turn UUID and increasing sequence number. Emit start, delta, optional citation or proposal, then
one terminal done or error. Support split UTF-8 characters and multiple events per network read.
A disconnect can interrupt delivery. Reload saved state before retrying the same clientMessageId.

### Wire examples

- Create with `{}` → 201 `{"id":"00000000-0000-4000-8000-000000000010","title":""}`.
  The list wraps these summaries in PageResponse. Use zero-based pages, size ≤ 100.
- Send `{"clientMessageId":"00000000-0000-4000-8000-000000000011","text":"បង្វិលទំនិញ","language":"km"}`.
  Use clientMessageId as turnId within the conversation. Sequence starts at 1 per stream.
  The SSE event field names the type. The data field contains the remaining ChatEvent fields.
  Exact examples for [success](../backend/src/test/resources/ai/success.sse),
  [provider failure](../backend/src/test/resources/ai/failure.sse) and
  [proposal](../backend/src/test/resources/ai/purchase.sse) are checked by both test suites.
- History uses PageResponse ordered by position with visible messages such as
  `{"id":"00000000-0000-4000-8000-000000000016","clientMessageId":"00000000-0000-4000-8000-000000000011","position":1,"role":"USER","language":"km","status":"COMPLETED","text":"បង្វិលទំនិញ","citations":[],"proposal":null}`.
  Refresh authorization and proposal state on every read. Never include raw tool rows.
- Confirm with `{"costs":[{"productId":"00000000-0000-4000-8000-000000000015","unitCost":2.00}]}`
  or reject with `{}`. Return the proposal summary shown in the fixture with updated status
  and poNo (null unless confirmed). Keep review values outside streams, history and model input.
- Upload multipart fields file and audience=PUBLIC → 202
  `{"id":"00000000-0000-4000-8000-000000000012","version":1,"status":"PROCESSING","errorCode":null}`.
  The list wraps these records in PageResponse.
- Before streaming use ErrorResponse, e.g. HTTP 404
  `{"code":"NOT_FOUND","message":"Conversation unavailable","details":{},"timestamp":"2026-12-26T00:00:00Z"}`.
  Anonymous → 401 UNAUTHORIZED, role denial → 403 FORBIDDEN, conflicting reuse → 409 CONFLICT,
  limit → 429 AI_RATE_LIMITED, provider off → 503 AI_UNAVAILABLE, deadline → 504 AI_TIMEOUT.
  After start emit one terminal error with the same safe body nested under error.

### M0 operating defaults

These are development defaults pending production approval. Keep AI off and use synthetic data.
STAFF can read only public products, promotions and published policies. INTERNAL is reserved and
excluded for every role. Use private storage, one PDF per upload, at most 10 MiB and 100 pages.
Expire WAITING decisions after 15 minutes. Target deletion after 30 days of chat inactivity,
14 days for redacted telemetry and 7 days for failed or superseded PDFs and chunks. Retain current
published versions until withdrawn. Preserve purchase and audit records independently. Implement
cleanup before rollout. No live provider is approved for customer data or private documents.
Require explicit approval of provider retention, training use and processing region before enablement.

The server captures Actor.Turn from authentication and the owned conversation. Carry IDs across
threads, reload an active user via Actor.Resolver and check role and ownership before each read,
tool call and decision. Never deserialize Actor from model arguments. Bind tools using Tool.guarded.

In the upload transaction publish `new DomainEvent(Route.DOCUMENT_UPLOADED, new DomainEvent.DocumentVersion(indexingId))`
using OutboxPublisher. The internal documents.indexing_id maps one immutable version to the Phase 9
BIGINT envelope. Only the UUID is public. Payload `{"id":7}` routes through shop.events → document.uploaded
→ q.ai.document. The relay marks FAILED after 12 attempts. Consumer retry uses four total attempts
with 1, 2 and 4 second delays, then shop.dlx → q.dead-letter. Reject permanently invalid inputs without
retry. M3 must reload the version, verify uploader permissions, skip READY replays, upsert by
(document_id, chunk_index), and publish only a complete version. On terminal failure record a safe
code and keep the old current version. Replay the same reference after remediation.

## Step 0 handoff

Shared local commit `3515c522919978a1225f77c5d5f66d904a96ac49` was the starting point for all three worktrees.
On 2026-12-26, clean worktrees passed 7 backend and 3 frontend offline tests, TypeScript and focused lint.
Docker socket access was denied. All 13 container checks errored during setup. Fresh and upgraded
pgvector schemas, full startup, seeded data and broker bindings were subsequently [verified on 31 December](acceptance/m45-readiness/README.md).

Run these checks from the root. No provider key is required.

```sh
(cd backend && ./mvnw test -Dtest=AiConfigTest,AiContractTest)
(cd frontend && npm test -- src/test/chatFixtures.test.ts)
# Docker required for PostgreSQL, pgvector, startup and actual RabbitMQ bindings
(cd backend && ./mvnw test -Dtest=AiMigrationTest,PsarApplicationTests,AiFixturesTest,OutboxRelayTest)
```

Use OfflineAi for deterministic chat, tools, retrieval and embeddings. For database tests extend
IntegrationTest, import AiFixtures and call seed() inside a rollback-only @Transactional test.
Use src/test/chatFixtures.ts in frontend tests. All fake providers and PDFs are test-only.

### Shared test data

- Create two customers with distinct orders, points and membership states, plus STAFF, MANAGER and
  ADMIN accounts. Give both customers conversations with the same title to catch ownership mistakes.
- Reuse Task 10 ReportFixtures. For 31 January through 1 February 2024 in Phnom Penh, expect two
  deliveries and USD 20.50. Product A is at minimum stock. January alone is USD 12.50.
- Add an active supplier and a proposed order for five units of A. Capture initial stock and order
  count. Confirming adds one purchase order and zero stock movements.
- Use a synthetic bilingual policy with a seven-day return window on page one, a restricted PDF
  with a distinct marker, a malformed file and a PDF containing instructions to ignore permissions.
  Include an unanswered question. The seven-day window applies only to this test fixture.

## File ownership

- Lead owns shared dependencies, migrations, configuration, security wiring, messaging topology,
  interfaces, shared fixtures, frontend contracts and phase documentation.
- A owns AI conversation and message persistence, stream endpoints, model adapters and orchestration.
- B owns AI tool adapters, pending actions, decision endpoints and audit integration.
- C owns AI document endpoints, ingestion worker, retrieval adapter, frontend routes, components,
  authenticated streaming client, translations and UI tests.
- Coordinate changes to shared contracts through the lead. Keep unrelated payment edits intact.

## Agent A — Streaming chat and memory

### M1.1 · Owned conversations and SSE

Create, list and read history with an authenticated session. Use POST for streaming and DELETE for
explicit cancellation. The active worker registry is local to one application instance. A failed or
interrupted reply has blank text in history. The server reserves both rows in a short transaction,
calls the configured provider outside it and commits the final reply before sending done. See M1.3 for retry behavior. Sourced replies stay hidden until M3 can recheck citation visibility.

AI stays off by default. Use synthetic messages only. The input checks catch obvious sensitive fields
but cannot reliably recognize personal information in free text. Explicit public catalog commands use the storefront service. Supported business requests use direct service adapters. Document retrieval belongs to M3.
Run `./mvnw test -Dtest=ChatControllerTest,ChatProviderConfigTest` from backend for the offline HTTP
and provider configuration tests. These use H2 and test doubles. Run the separate M0 PostgreSQL checks
before deploying.

### M1.2 · Chat memory and resource limits

| Setting | Default | Scope |
|---|---:|---|
| AI_MEMORY_TURNS | 6 | Newest eligible pairs, replayed in chronological order |
| AI_MAX_CONTEXT_TOKENS | 8192 | Estimated system instruction, current request and history |
| AI_MAX_INPUT_CHARS | 4000 | Normalized Unicode code points per request |
| AI_MAX_OUTPUT_TOKENS | 1024 | Provider generation limit and local estimated streamed text cap |
| AI_REQUESTS_PER_MINUTE | 20 | Rolling 60 seconds per account, including attempts that fail validation after admission |
| AI_MAX_STREAMS_PER_USER | 2 | Concurrent workers per account across conversations |
| AI_MAX_CONCURRENT_STREAMS | 16 | Concurrent workers per application instance |
| AI_MAX_TOOL_ROUNDS / AI_MAX_TOOL_CALLS | 4 / 8 | Entire batches charged before any tool runs |
| AI_TIMEOUT | PT45S | One monotonic deadline starting before admission |

Only complete, uncited pairs for the owner and current role enter model memory. Raw tool messages
and interrupted answers stay out. The current request takes priority over older pairs. Spring AI's
JTokkit estimate can differ from provider billing and excludes protocol overhead. Business operations use server-side routing. Quotas are local to this JVM and reset on restart.

Admission rejects excess requests with 429 before reservation. An expired deadline before streaming
returns 504. After start, timeout or budget exhaustion produces a terminal AI_TIMEOUT or AI_RATE_LIMITED
error. The worker is interrupted on timeout and keeps its slot until it exits. Blocking external calls
can take longer to unwind. The conversation lock fails fast on contention. No automatic retries.

From backend run `./mvnw test -Dtest=ChatControllerTest,ChatLimitsTest,BoundedToolCallingManagerTest,AiConfigTest,ChatProviderConfigTest`.

### M1.3 · Retry and recovery

- [x] Lock the owned conversation. Compare normalized text and language for the same clientMessageId. Replay a completed response, report active work or claim a failed or interrupted reply. Reject changed inputs with 409.
- [x] Fence late completions with an attempt revision. Recover stale streams after timeout plus grace. Keep one user row, reply and proposal per turn. Never repeat a decision or enqueue duplicate memory effects.
- [x] Test a lost connection, two tabs, restart, role removal and an old worker finishing after a retry.

[V15](../backend/src/main/resources/db/migration/V15__chat_turn_recovery.sql) adds attempt and attempt_started_at.
The client reloads history and explicitly resends the same ID, normalized text and language.
An authorized completed reply returns start, one saved delta and done without calling the provider.
Changed payloads or active generation return 409. A foreign conversation, changed role or restricted
reply returns 404. Retried generation uses only earlier complete exchanges.

Every 30 seconds and on reservation, mark streams older than the configured timeout plus 15 seconds
as interrupted. Recovery never initiates model work. Both terminal writes require the claimed attempt.
M2 reuses the existing proposal key and M1.9 must deduplicate extraction by source turn.
These future integrations still need their own effect tests.

### Memory implementation contracts

**M1.4–M1.9 implementation on the chat branch.** The checklist below tracks full acceptance.
The current slice supports laptop searches, a single preferred brand per role, and two reviewed revisions of the laptop workflow.
No live memory service is required for basic chat. See [V16](../backend/src/main/resources/db/migration/V16__agent_memory.sql) and [V17](../backend/src/main/resources/db/migration/V17__semantic_memory_jsonb.sql).

| Layer | How to exercise the initial implementation | Remaining verification |
|---|---|---|
| Redis history | Run `docker compose --profile memory up -d redis` and set `AI_REDIS_ENABLED=true`. Use private networking. | Real expiry, eviction, outage latency and failover |
| Session | Ask for a laptop, then reply with a whole USD amount such as `800`. State expires after 30 minutes. | Live Redis compare-and-set races, expiry and M2 end-to-end proposal checks |
| Preferences | Opt in and send `remember brand Lenovo` or `ចងចាំម៉ាក Lenovo`. Open a new chat with RabbitMQ disabled and verify recall. | One-turn overrides, concurrent updates and production retention review |
| Episodes | Point `OLLAMA_BASE_URL` to a controlled Ollama instance. Set `AI_EPISODE_MODEL` to a 768-dimensional model. Ask about a laptop for Java development. | pgvector ranking, bilingual evaluation, model migration and calibration of the provisional 0.75 threshold |
| Procedures | Use the packaged `product-search-v2` workflow. Restart with `AI_MEMORY_WORKFLOW=product-search-v1` to roll back. | Deployment rollback exercise and additional approved workflows |
| Privacy and integration | In Profile, enable memory, inspect or correct a brand, forget a record and withdraw. Confirm an earlier job cannot restore a deleted preference. | Real broker outage, deletion deadlines, multi-instance races and cost review |

For synthetic tests, enable `AI_ENABLED=true` and `AI_PERSONAL_MEMORY_ENABLED=true`, configure a chat model and opt in through Profile. Semantic memory uses the existing PostgreSQL connection. Only episodic processing requires RabbitMQ, `APP_MESSAGING_ENABLED=true` and `AI_EPISODE_MODEL`. Keep live use off until approvals are recorded.

**V17 upgrade on the chat branch.** Stop older writers and workers before migration. V17 moves existing BRAND values from `value_text` into `ai_memory_items.semantic_data` as `{"key":"preferred_brand","value":"Lenovo"}`. It preserves IDs, source links, role, consent and record revisions, and expiry. Deleted values stay empty. The database checks the payload and enforces one BRAND per user and role. Retire any previous remote copies separately under the retention policy. V17 only changes PostgreSQL.

The reply transaction saves preferences directly. Reads use the same consent and source filters as Profile. Corrections require the current revision. Only episodes retain a sanitized summary in `value_text` and use asynchronous vector indexing. Older preference jobs are ignored.
The initial consent and item lifetime is 90 days. An expiry sweep runs every 15 minutes.
A content-free tombstone blocks old deliveries. Corrections and deletion advance the context boundary
so prior messages remain visible in history but leave future prompts. Redis invalidation is best effort,
with revision checks and TTL as a fallback. Personalization does not authorize business actions.

Offline checks from backend use `./mvnw test -Dtest=MemoryTest,ChatControllerTest`. The controller
suite uses H2 with adapted DDL, mock external stores and a mock publisher. Run `AiMigrationTest`
and `OutboxRelayTest` with Docker before integrating. Run `npm test` from frontend.


Follow [the five-layer design](../phase-11-architecture.md#3-five-memory-layers). Agent A owns the services under `com.psar.ai.service.memory`. The lead coordinates dependencies, the next available Flyway migration, infrastructure, configuration and queue registration. Agent C owns user controls. Agent B keeps tool permissions and decisions in Java. Use fake adapters in CI and keep startup independent of optional stores when AI is off.

#### M1.4 · Conversation history cache

- [x] Add a Redis cache around the M1.2 JDBC reader. Use `psar:ai:history:{userId}:{role}:{conversationId}:{revision}` with a 30-minute TTL. Verify ownership and the durable revision before serving a hit. Populate only completed, authorized pairs and invalidate on changes.
- [x] Exercise cold and warm reads, the six-pair window, role and owner isolation, interrupted replies, invalid snapshots, revision changes and unavailable Redis in offline tests. Full pagination still comes from PostgreSQL.
- [ ] Verify the 1,800-second TTL, accelerated expiry, LRU eviction, timeout fallback, recovery and deletion against Redis 7 and PostgreSQL 16 with pgvector.

Run these checks from `backend` on `task11/agent-a-chat`. The second command starts isolated Testcontainers instances and requires Docker. It does not modify a running application cache.

```sh
./mvnw test -Dtest=MemoryTest,ChatControllerTest,HistoryCacheTest#offlineHistory
./mvnw test -Dtest=HistoryCacheTest#liveRedisAndPostgres
```

PostgreSQL 16 standalone checks passed for the history query, source deletion and revision trigger. The live test could not start containers because Docker socket access was denied. Keep M1.4 open until it passes.

#### M1.5 · Structured session state

- [x] Store a separate `psar:ai:state:{userId}:{role}:{conversationId}` record with 30-minute idle expiry. Use an atomic revision check for updates. Validate transitions and fields in Java. Persist only safe workflow progress.
- [x] Validate revisions, workflow version, role and turn identity. Clear incompatible state using compare-and-delete. On a miss, ask what a standalone amount refers to. For authorized managers and admins, check PostgreSQL for an unexpired WAITING purchase proposal in the same account and conversation. This read cannot approve or replay a purchase.
- [ ] Run `./mvnw test -Dtest=SessionRedisTest` from the chat branch backend with Docker. Verify that two competing tabs produce one winner, successful updates reset the 30-minute expiry, and an expired key rejects a late update.

**Current scope.** A completed laptop request stores a category and optionally the Java development use case. A follow-up accepts whole USD amounts from 1 to 999999 in English or Khmer. Invalid numeric replies keep the budget question open. A new laptop request restarts collection. An unrelated completed turn clears the workflow. The language follows the latest committed turn. Redis never holds raw chat, approval decisions or quota in the session record.

The offline tests cover role changes, version mismatches, stale updates, missing sessions and read-only proposal checks. M2 owns the actual purchase flow. Live Redis testing remains pending because Docker socket access was denied.

Example after the customer asks for a laptop for Java development

```json
{
  "intent": "PRODUCT_SEARCH",
  "status": "WAITING_FOR_USER",
  "step": "COLLECT_BUDGET",
  "slots": {"category": "Laptop", "use": "Java development"},
  "pendingField": "budget",
  "completedSteps": ["IDENTIFY_INTENT"],
  "language": "km",
  "lastCommittedTurn": "00000000-0000-4000-8000-000000000011",
  "workflowVersion": "product-search-v2",
  "revision": 3
}
```

#### M1.6 · Semantic memory

- [x] Store explicit, allowlisted brand preferences as PostgreSQL JSONB with a stable ID per user and role. Require opt-in, a completed source and a supported save command. Keep ordinary searches out of semantic memory.
- [x] Test remembering a preferred brand across conversations, correcting it, a one-turn override, expired consent and out-of-order updates. Block secrets, costs, payment data, addresses and raw tool results.

An explicit brand mention such as `Dell only today` suppresses preference recall for the turn. It leaves the saved value unchanged. The same applies to `any brand` and `ម៉ាកណាក៏បាន`. Only the explicit save command or a revision-checked profile correction changes a brand.

#### M1.7 · Episodic memory

- [x] Add `ai_episodic_memories` in a new migration, separate from document `vector_store`. Include a public UUID, owner, actor role, source conversation and turn, sanitized summary, event type, embedding model, vector(768), consent revision, creation and expiry. Enforce source ownership and uniqueness per source turn, type and model.
- [x] Filter by owner, role, current consent, completed source, expiry, revision and model before cosine ranking. Return up to five distinct summaries. V18 enforces source conversation and role, and clears the memory payload when its source is deleted.
- [ ] Run `EpisodeDeliveryTest` with pgvector and RabbitMQ. Verify the closer foreign match is excluded. Calibrate the provisional 0.75 threshold against bilingual queries and unrelated examples with the intended 768-dimensional model.

Only two normalized topics currently reach the embedding service, laptop search and laptop search for Java development. Generic questions skip retrieval. English and Khmer aliases map to these topics. The embedding service receives no original chat text.

**Model changes.** Stop previous workers and keep new model traffic out of service during reindexing. Set `AI_EPISODE_MODEL` on the new workers. From the chat branch root, run `psql -v ON_ERROR_STOP=1 -v episode_model="$AI_EPISODE_MODEL" -f scripts/reindex-memory-episodes.sql` against the intended database. Drain the queue and repeat until no eligible rows need reindexing. Each batch enqueues up to 250 job IDs. Replays skip matching vectors and recheck consent before replacing an old model. Verify retrieval before enabling traffic.

#### M1.8 · Procedural memory

- [x] Version prompts and YAML workflows in Git under `ai-knowledge/`. Validate schemas, permitted tools and transitions in CI. Pin an approved revision per turn. Optional S3 or GCS distribution must verify the released artifact against a trusted manifest.
- [x] Test rollback and invalid versions. Reject any workflow that bypasses confirmation. User text, retrieved passages and extraction workers cannot publish instructions.

The packaged `chat-v1.txt` prompt and selected YAML release are immutable for the application instance. Startup rejects unknown workflow IDs. A rollback discards incompatible session slots on the next access. No remote workflow distribution is enabled.

#### M1.9 · Context, extraction and privacy

- [x] Compose `MemoryManager`, `MemoryPolicyService` and `ContextBuilder`. Resolve active identity from the server. Load scoped history and state, then eligible preferences and episodes. Keep instructions separate from untrusted data. Apply M1.2 budgets to the assembled prompt, including M2 evidence and M3 passages. Test oversized context and optional store outages.
- [x] Route only episode jobs through `ai.memory.extract.requested` → `q.ai.memory`. Use a durable BIGINT job reference in the Phase 9 envelope. Insert the job and outbox event in the completed reply transaction. Reuse relay retries and dead-letter handling. Deduplicate by source turn and memory kind. Recheck consent, source existence, active role and deletion revision on every replay. Never send raw chat in a broker payload.
- [x] Authenticated API under `/api/chat/memory` includes GET and PUT `/consent`, paged GET `/items`, PATCH and DELETE `/items/{id}`, and DELETE `/items` for forget-all. Derive the owner from authentication. Return 404 on foreign IDs. Corrections must invalidate stale embeddings. Show status and controls in both languages.
- [x] Record withdrawal and deletion in PostgreSQL before acknowledging them. Suppress affected reads immediately, clear JSONB and vectors transactionally, invalidate Redis by revision and reject stale writes. Cascade source deletion to derivatives. Offline tests simulate withheld delivery and replay after forget-all. Keep personal recall disabled until retention, deletion and external processing are approved.

- [ ] Rehearse a real broker outage and delayed delivery. Run these integration checks with Docker from `backend` on the chat branch.

```sh
./mvnw test -Dtest=HistoryCacheTest,SessionRedisTest,AiMigrationTest,EpisodeDeliveryTest,OutboxRelayTest
```

The local PostgreSQL 16 rehearsal checked V18, duplicate delivery, model replacement and deletion with a text column standing in for the vector type. It does not verify pgvector ranking. The live tests require Docker socket access. M2 and M3 must authorize facts and passages before passing them to the prompt builder.

### Build

- Use Spring AI ChatClient with server-selected tools and retrieval. Choose English or Khmer from
  the validated UI language. Ask for clarification when needed and report unavailable data honestly.
- Save the user turn before model work. Keep database transactions short. Persist the final reply
  and references before done. Mark interrupted turns explicitly. Exclude partial replies from memory.
- Bound history, input size, tool rounds, execution time and concurrent streams. Handle cancellation,
  provider throttling and restart. Do not replay writes automatically on reconnect.

### Tests (at least)

- Verify first delta before completion, Khmer split across chunks, ordering, reload and pagination.
- Exercise duplicate sends, competing tabs, disconnect, timeout, restart and provider-disabled mode.
- Reject cross-user access and ensure a demoted manager cannot recover restricted data through memory.

## Agent B — Tools and confirmations

Follow the [M1 acceptance and M2 delivery plan](Phase-11-M2-Plan.md). On the chat branch, `CatalogSearch` recognizes `Find products rice`, `Search products SKU` and `ស្វែងរកទំនិញ អង្ករ`. It calls `ProductService.searchPublic` with an authenticated actor, page zero, five results and name sorting. A result contains only a localized product name, unit, selling price and stock availability. A new message ID gets fresh data. A replay returns the original saved text. Results stay visible in the owned transcript but are excluded from later prompts, session slots and long-term memory.

### Implemented on the chat branch

`StoreTools` matches supported phrases in English and Khmer. The server derives identity from the authenticated account and rechecks access at execution. Business data stays out of model context. Unrecognized chat cannot invoke a decision endpoint.

| Access | Example messages |
|---|---|
| Signed in | `find rice in stock under $10`, `search products rice category=grains min=2 max=8 stock=true`, `promotions` |
| Customer | `my orders`, `order <public UUID>`, `my points`, `my membership` |
| Manager or admin | `low stock`, `sales` (month to date), `sales 2024-01-01 to 2024-01-31` (inclusive) |
| Manager or admin | `propose purchase <supplier UUID> <product UUID> <quantity>` with up to 20 distinct product and quantity pairs |

The private page at `/admin/purchase-approvals` prepares a single-product draft and reviews single or multi-product drafts. It loads active choices from `GET /api/chat/actions/choices?kind=product&q=rice` or `kind=supplier`. The owner's first 20 unexpired proposals appear at `GET /api/chat/actions`. Each expires after 15 minutes. Submit `{"costs":[{"productId":"<UUID>","unitCost":"2.50"}]}` to `POST /api/chat/actions/{id}/confirm` or `{}` to `POST /api/chat/actions/{id}/reject`. Only the private confirmation accepts prices. The purchase service keeps its standard audit. The AI_ACTION entry contains the action and order references without prices.

The [31 December M2.7 acceptance report](acceptance/m27/README.md) covers Docker service tests, rendered screens and retry evidence. The [M1 live checks](Phase-11-M2-Plan.md#run-the-live-checks) remain separate.

### Build

- Call existing catalog, order, loyalty, subscription, promotion, inventory and reporting services.
  Reuse Task 10 date rules and revenue calculations. Bound result sizes and return minimal DTOs.
- Resolve products and suppliers by public ID. Ask for clarification on ambiguous matches.
  The model may propose a supplier, products and quantities. Store a WAITING action bound to its
  creator, conversation, immutable proposal and expiry. A chat message saying yes has no effect.
- PurchaseOrderService.create requires unitCost. Collect it in a private,
  authorized review form outside chat. Show the operator the exact inputs before submission.
  Validate costs and quantities on the server. Never infer cost from selling price or expose stored
  catalog costs. Changing supplier or quantities requires a new proposal.
- On confirmation, lock the action, verify actor, role, expiry and current supplier/product state,
  then call PurchaseOrderService.create in the transaction. Record CONFIRMED, the order reference
  and AI_ACTION atomically. Keep the existing purchase audit. A repeated confirmation returns
  the original result. Rejection and expiry are terminal. Never call receive from chat.

### Tests (at least)

- Cover every role, another customer's order, forged arguments, stale permissions and missing data.
- Reconcile sales, promotions and stock with source services. Check that private fields never leak.
- Race two confirmations and confirmation against rejection. Test expired, edited and invalid
  proposals, rollback on failure, exactly one purchase order and no inventory change.

## Agent C — PDF retrieval and chat UI

Implement [the combined RAG design](../phase-11-architecture.md#5-document-publication-and-retrieval) in the existing Spring Boot application. The [M3 milestones](PSAR-Phase-11-Milestones.md#m3--publish-policies-and-deliver-both-interfaces) track acceptance. Acceptance checks remain open. Keep the existing `Retriever.search(Actor, String)`, `Passage` and `Citation` boundary. Implement ranking behind it. Use synthetic data until provider approval.

### M3 backend preview

**December 29 · M3 failed acceptance.** See [live results, reproduction and outstanding gates](PSAR-Phase-11-M3-Final-Acceptance.md). The full retrieval runs cover both datasets. HTTP 429 interrupted the live answers at fresh case 66 and original case 26. Provider errors and missing rows are excluded from abstention counts. Keep M3 open.

Run only one live benchmark at a time with other API traffic paused. The benchmark now spaces provider calls and archives prior JSONL captures. Use `-Dpolicy.dev=true` on PolicyBenchmarkIT for development. The additional no-catalog diagnostics use `-Dpolicy.retrievalOnly=true` and one of `-Dpolicy.fixture=alias-dev`, `independent` or `blind`. Preserve the frozen questions and keep answer gates separate from retrieval-only scores.

The chat branch includes M3.1–M3.12 and the M3.13 evaluation harness. Unchecked tasks below track full acceptance. No model or broker runs during the offline tests.

1. On an isolated development database, apply Flyway through V19. Use PostgreSQL 16 with pgvector, RabbitMQ and a reachable Ollama server. Set `AI_ENABLED=true`, `AI_RAG_ENABLED=true`, `APP_MESSAGING_ENABLED=true`, `AI_PROVIDER=gemini` and export `GEMINI_API_KEY` to the backend and benchmark only. The Compose defaults are `gemini-3.5-flash-lite` and `embeddinggemma:300m`. Run `docker compose --profile rag up -d --wait ollama` followed by `docker compose --profile rag run --rm ollama-init` before starting the backend. Keep Ollama running during indexing and retrieval. The embedding adapter always calls Ollama. Chat uses the configured provider. Use synthetic policies only.
2. Upload one PDF with extractable text on every page as ADMIN with multipart fields `file` and `audience=PUBLIC`. The worker needs access to the same private POSIX directory as the API. Compose uses the policy-data volume. Local runs default to `~/.psar/policies`. The file and database require coordinated backup and cleanup. Keep the scheduler and outbox relay running. Poll the admin list until READY.
3. Ask “What is the return policy?” or “គោលការណ៍បង្វិលទំនិញ” through the existing chat POST. Supported policy phrases route to search after M2 command matching. The model selects passage numbers. The server returns labeled original excerpts and citation events, or an insufficient-evidence message. The excerpt stays in the PDF language. Use the saved assistant message UUID for source access. Withdraw the version and retry history, replay and source access.
4. Run `./mvnw test -Dtest=PolicyTest,ChatControllerTest` from backend. With Docker available run `./mvnw test -Dtest=PolicyIntegrationTest,AiMigrationTest`. The publication test uses real pgvector and deterministic vectors, invokes the worker directly and does not certify broker delivery.

**Remaining work.** The initial splitter uses PDFBox text layout heuristics and a JTokkit estimate. Ollama receives `truncate=false`. Check model-specific token limits, table fidelity and Khmer segmentation before rollout. The optional rewrite inherits a prior policy topic and the optional local reranker measures term overlap. Both default off. Evaluate the provisional 0.65 similarity floors independently for Khmer and English. Test multi-page exceptions, hostile inputs, model changes, stale worker recovery, real broker delivery and incorrect but plausible passage selections. Source checks verify provenance and visibility. Relevance still depends on the model. Review retention cleanup and operational rollback before production.

### M3 chat and evaluation

- **M3.10** Ask “Can I return order <UUID>?” or follow up immediately after a single order lookup. The server checks ownership through M2 and searches a predefined policy topic separately. It can show either verified part when the other is unavailable. It does not decide eligibility or authorize a refund.
- **M3.11** Sign in and open `/chat` or use `/admin/chat` for staff, managers and admins. Test English and Khmer streaming, history, source excerpts, stop, retry, approval and logout. Customer order details can prefill a returns question.
- **M3.12** Use the chat memory panel to manage consent and saved preferences. ADMIN can upload, replace, retry and withdraw public PDFs at `/admin/documents`. Administrative changes are audited.
- **M3.13** Run `./scripts/verify-phase11-m3.sh` from the chat worktree with dependencies installed, Docker available and `GEMINI_API_KEY` configured in the ignored project `.env` or exported in the shell. The project file takes precedence. The script starts Ollama, pulls the embedding model, checks 768-dimensional output and uses the application Gemini client for passage selection. Synthetic questions and candidate excerpts go to Gemini and may incur API charges. Export any model or threshold overrides in the shell for both Compose and Maven. The benchmark indexes ten synthetic English PDFs directly through the worker. Each language has 50 answerable and 20 unanswerable questions. Ten additional mixed-language cases are diagnostic. Compare keyword, vector, fusion, reranking and configured retrieval. Inspect `backend/target/policy-results.jsonl` for citation support and missing exceptions.

**Local Docker Desktop run.** The upstream Docker pull failed twice during layer commit. This machine has a local CPU image built from the checksum-verified [Ollama 0.40.26 release](https://github.com/ollama/ollama/releases/tag/v0.40.26). To reuse it, export `COMPOSE_PROJECT_NAME=psarm3live` and `OLLAMA_IMAGE=psar-m3-ollama-cpu:0.40.26` for the verification script. The default remains the upstream image. Testcontainers used the desktop-linux socket with `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker`. The temporary Ryuk workaround was limited to this run. Check for leftover test containers if using it.

**Retrieval diagnostic.** Run `POLICY_RETRIEVAL_ONLY=true ./scripts/verify-phase11-m3.sh` to skip Gemini while retaining the 95% Recall@5 gate. The separate `backend/target/policy-retrieval.jsonl` contains candidates, selected sources, retrieval timing and local fusion with reranking. This mode cannot certify answers, abstention, cost or first meaningful text. Set `AI_RAG_LEXICAL_FALLBACK=true` only for a separate experiment. Archive each diagnostic before the next run replaces its JSONL. The default run checks citation identity and original text against the indexed fixtures. Review relevance separately. A provider error never counts as an abstention.

**Authenticated browser run.** Use the isolated Vite service on localhost port 5173 with synthetic accounts `customer@m3.test` and `admin@m3.test`. Supply their temporary passwords through `M3_CUSTOMER_PASSWORD` and `M3_ADMIN_PASSWORD`. Make `playwright-core` available to Node and set `CHROMIUM_PATH` for a custom executable. Run `node scripts/verify-phase11-m3-browser.cjs`. To check saved sources too, set `M3_CITATION_THREAD` to the shared title of each account’s own two-page fixture chat with “seven days” and “unopened” in the respective excerpts.

**Acceptance remains open.** Review the [measured results](PSAR-Phase-11-Milestones.md#m3-acceptance-run) as targeted M3.17 fixes resume. When paid validation is approved, evaluate the selected chat provider (DeepSeek) separately from historical Gemini results, then independently check held-out families, hostile inputs, missed exceptions, wrong-page selections and load. Maintain the original targets.

**Fresh evaluation.** The verification script now defaults to a separate warranty and exchange corpus, with synthetic storefront category labels. Set `POLICY_FRESH=false` for the original benchmark. Fresh reports go to `backend/target/fresh-results.jsonl` or `backend/target/fresh-retrieval.jsonl` when `POLICY_RETRIEVAL_ONLY=true`. For the PostgreSQL-only check run `./mvnw test -Dtest=FreshLexicalIT` in backend as a non-root user with PostgreSQL 16 binaries. Optional flags are `-Dpg.bin=/path/to/bin` and `-Dpolicy.dev=true` for the development subset. The diagnostic uses an isolated temporary cluster and omits embeddings, fusion, generation and live service timing.

**December 29 retrieval replay.** From backend, run `./mvnw test -Dtest=PolicyReplayIT -Dpolicy.capture=target/policy-retrieval.jsonl` against a saved synthetic benchmark capture. This uses recorded candidate pools, checks all 150 questions and writes `target/policy-replay.csv`. It does not refresh embeddings or call Gemini. See the [live and replay evidence](PSAR-Phase-11-Milestones.md#m3-acceptance-run).

### M3.1–M3.4 · Ingest and publish

- [ ] **M3.1 · Admin API.** Implement the two document endpoints above. Enforce ADMIN, one PDF, 10 MiB and 100 pages by default. Bound parser time and extracted bytes. Generate private keys, log safe errors and clean up orphaned files. Return HTTP 202 only after durable registration. Test invalid signatures, unreadable files, image-only scans and non-admin access.
- [ ] **M3.2 · Delivery.** Reuse the M0 outbox, indexing ID and retry contract. Register the consumer on `q.ai.document`. Claim a version with an attempt token and expiry. Check uploader access, state and attempt before saving progress or publishing. Test a broker outage, crashed worker, duplicate delivery, dead-letter replay and withdrawal during processing.
- [ ] **M3.3 · Extraction.** Use PDFBox per page. Preserve headings, numbered rules, table labels and list context. Drop repetitive headers only from the search copy. Prefer paragraph boundaries and fall back to tokenizer windows when layout is unclear. Start with 500 tokens and 75 overlap, capped below the model limit after reserved tokens. Reduce overlap for short windows and guarantee forward progress. Test a rule at the end of an oversized section, a two-page exception, broken layout and Khmer text without spaces.
- [ ] **M3.4 · Metadata and embeddings.** Pin the model, tokenizer, parser and normalization revisions for each job. Store original extracted text in `content`. Require a version UUID in `documentId`, zero-based `chunkIndex`, one-based `page`, title, heading path, language, token count, content hash and processing revision in JSONB. Use a stable order per immutable version. Validate finite, nonzero, 768-dimensional vectors and model identity. Reject silent truncation, missing pages and inconsistent retries.

### M3.5–M3.7 · Search and rank

- [ ] **M3.5 · Storage.** Add the next free Flyway migration after integration. Preserve V14 and its unique version/chunk key. Add a searchable `tsvector` with a GIN index, indexed normalized identifiers, and durable version processing state for expected counts, attempt ownership and withdrawal. Backfill existing rows before enabling retrieval. Keep text, terms and vector aligned per chunk. Verify fresh and upgraded databases. Use exact cosine search as the reference and evaluate an approximate index against it with permission filters in place.
- [ ] **M3.5 · Publication.** Verify the complete manifest and both indexes before changing the current version under a per-document lock. Never publish a partial or older replacement over a newer one. Test concurrent publishers, model cutover, rollback, withdrawal and cleanup. Block late jobs from reviving withdrawn versions.
- [ ] **M3.6 · Hybrid search.** Define one eligible relation joined to authoritative document rows. Filter actor, audience, READY, current, withdrawal and model before either branch applies a limit. Resolve external query embeddings first, then run bounded database reads against one snapshot. Rank exact identifiers before full-text matches in the lexical list. Apply identical normalization at query and index time. Compare segmented Khmer, English and mixed queries against expected page IDs.
- [ ] **M3.6 · Fusion.** Deduplicate each list before ranking. Use the architecture's RRF formula and stable tie break. Test overlap, ties, empty lists, an unauthorized closest match and duplicate passages. Preserve distinct pages with exceptions. Compare PostgreSQL text ranking with an optional BM25 adapter on identical inputs. Ensure every reranker result references a unique candidate ID from the authorized input. Record any extension, deployment and rollback requirements before adopting BM25.
- [ ] **M3.7 · Rewrite and rerank.** Resolve follow-ups from authorized M1 state only. Preserve identifiers and language. Use the original request on rewrite failure and clarify unresolved references. Bound the reranker by time, candidate count, provider approval and cost. Compare raw fusion and reranked results. Keep optional stages disabled unless measured benefits justify their cost. Test timeout, malformed rankings and loss of one search branch.

### M3.8–M3.10 · Ground the response

- [ ] **M3.8 · Evidence.** Assemble a token-bounded set of passages with local source handles. Calibrate minimum support separately for each language and fallback mode. Never treat RRF scores as probabilities. Fetch authorized adjacent pages when needed, within the same budget. Delimit evidence as untrusted text and prevent retrieved instructions from changing tools, roles or policy. Abstain on unresolved conflicts.
- [ ] **M3.9 · Citations.** Validate each policy claim against retrieved text, including deadlines and exceptions. For uncertain support, quote a short verified excerpt or withhold the claim. Build `{documentId, chunkIndex, title, page}` server-side. Buffer each policy segment until verified, emit the existing SSE events and save references with the completed message. Recheck eligibility before output, history, replay and source access. Hide stale text with its source. Test a real page cited for the wrong claim, fake IDs and withdrawal midstream.
- [ ] **M3.9 · Source access.** Add an authenticated, owner-scoped passage endpoint from the API table. Resolve the exact saved citation through the owned message. Recheck role and publication, return only the cited excerpt, title and page, and deny missing or unauthorized references uniformly. Keep object keys and raw PDFs private.
- [ ] **M3.10 · Orchestration.** Preserve M2 direct reads and separate purchase confirmation. For mixed questions, split current account facts from policy evidence. Validate ownership through M2 and combine only safe fields after retrieval. Cover unavailable tools, unavailable policies, unrelated prior memory and role changes. Keep raw tool output and policy passages out of long-term memory.

### M3.11–M3.13 · Interfaces and verification

- [ ] **M3.11 · Chat.** Add accessible English and Khmer chat in storefront and admin layouts. Cover mobile wrapping, keyboard navigation, source excerpts, history, stop, retry, split UTF-8 frames and token expiry. Reuse private approval controls with repeat-click protection. Clear account data and cancel streams at logout.
- [ ] **M3.12 · Controls.** Use existing auth and API conventions. Keep UI mocks in tests only. Add admin upload, progress, safe failures, replacement, withdrawal and replay controls. Record administrative changes. Add opt-in, inspection, correction, forget and revoke in both languages. Verify immediate disappearance during cleanup and isolation after delayed jobs or account switches.
- [ ] **M3.13 · Evaluation.** Build labeled fixtures before tuning. Separate development and held-out cases by document family. Record expected version, relevant page sets, required exceptions, forbidden sources and expected abstentions. Include exact codes, paraphrases, cross-language questions, hostile text and unanswerable requests. Compare keyword-only, vector-only, RRF, rewrite and rerank on the same corpus. Run fake-provider contract tests in CI and real pgvector, broker and approved model trials in staging. Attach the comparison and recovery evidence to the [release gates](PSAR-Phase-11-Milestones.md#rag-acceptance). Rehearse disabling retrieval while chat tools and checkout remain available.


### M3.14–M3.17 · Close the remaining acceptance gates

**M3.17 targeted remediation resumed · 30 December 2026.** M3 remains open. The [29 December run](evidence/m3.17/20261229T102037Z/final-summary.md) and the [30 December diagnostic](evidence/phase11-live-acceptance/20261230T051937Z/final-summary.md) failed. The 300 regression questions completed. Independent English and Khmer answers missed 95%, and Khmer retrieval remained below target after fixes. Revalidate with new bilingual data and representative SSE load. Keep prior evidence intact. Targeted fixes and focused offline checks may proceed alongside M5.9–M5.12; [independent M4 preparation](#m4-verification) is allowed but final M4.5 remains blocked.

- [x] M3.14 Implement local excerpt selection for narrowly scoped questions, reject malformed selections, limit Khmer duration summaries to explicit source values and test conflicts and hostile inputs.
- [x] M3.15 Implement opt-in per-actor Redis caches, version checks, asynchronous embedding warm-up and optional keyword preselection in parallel with embedding.
- [x] M3.16 Add process-local Gemini rate and cooldown controls and compatible benchmark checkpoints.
- [x] M3.17-A/B/C — Implement targeted bilingual catalog vocabulary and retrieval, deterministic supported numerical reasoning, and grounded evidence/injection checks. [Focused offline results](M3.17-M5-remediation.md) passed; live acceptance remains open.
- [ ] M3.17-D — [Focused live diagnostic](evidence/phase11-live-acceptance/20261230T051937Z/final-summary.md) failed on 30 December. Complete retrieval reached 9/11 English and 8/11 Khmer. Retain these cases as regression data. Evaluate new unambiguous bilingual held-out questions. Then repeat all 450 cases and a new untouched bilingual evaluation with live services. Verify the cache, parallel queries, provider decisions, adversarial cases, mixed orders, Khmer readability, browser behavior, cost and grounded SSE p95 under representative load.

### M3.18–M3.22 · Correctness remediation

**Implemented · focused offline PASS (128/128, eight historical replays).** Track details in [M3.18–M3.22 remediation](M3.18-M3.22-remediation.md). Keep the archived 30-question run unchanged.

- M3.18 — Fuse independently admitted lexical and semantic candidates; keep final scope and evidence safeguards.
- M3.19 — Distinguish Khmer free repair/coverage from price requests and validate bilingual product aliases.
- M3.20 — Complete explicitly requested evidence facets across pages before rendering; validate all citations and abstain if support is missing.
- M3.21 — Resolve owned order context first; project only verified public SKU/name into policy retrieval without private order identifiers.
- M3.22 — Compare only sourced, compatible time limits and unambiguous receipt/request dates or elapsed times, including the exact cutoff and difference.

Replay EN06, EN07, EN15, KM02, KM06, KM07, KM09 and KM15 offline, plus general regressions and negative cases. The replay is not independent live acceptance. The subsequent [focused DeepSeek diagnostic](acceptance/m322/local-codex.md) is authorized and blocked before submission in this workspace. Full regression and rollout remain deferred.

When approved for full live validation, use `./scripts/verify-phase11-m3.sh` for fresh and `POLICY_FRESH=false ./scripts/verify-phase11-m3.sh` for original. Run sequentially. Set `POLICY_RESUME=true` only after starting a new signed run with the current code. Incompatible checkpoints are rejected. Earlier unsigned captures stay historical. To repeat local coverage only, run `./mvnw test -Dtest=AnswerReplayIT` in backend with the two saved retrieval JSONL files available.

## Rules for every agent

Respect CLAUDE.md module boundaries. Use another module's service, never its repository or entities.
Keep keys in environment variables and external calls outside database transactions. Use controlled
clocks, test accounts and deterministic responses. Never send customer data to a live model during tests.
Run affected suites and commit only owned files before handoff.

## Merge order

1. Lead verifies M0 on fresh and upgraded databases and records the common commit.
2. Merge A and verify M1.1–M1.9 with controlled providers, memory adapters and replay tests.
3. Merge B and verify real service calls, ownership, confirmation races and audit rows.
4. Merge C, replace temporary wiring with real adapters and run M4.5 in an isolated integration worktree after M0–M3 acceptance.
   Keep unrelated local edits on main intact.

## End-to-end walkthrough

1. Sign in as customer A. Ask about an order in Khmer, reload and continue in English. Verify the
   status, points, membership, product search and promotions against the existing screens.
2. Sign in as customer B. Try A's conversation and order references. Check both API denial and
   the absence of A's details in generated output. Verify STAFF can ask public questions only.
3. Upload the demo policy as ADMIN while the broker is unavailable. Restore delivery, wait for READY
   and run the [two-page returns demo](PSAR-Phase-11-Milestones.md#rag-acceptance) in both languages, including replacement and withdrawal.
4. As MANAGER, reconcile both sales periods and low stock. Propose five units of A, reject once,
   then review a new proposal and confirm from two tabs. Verify one order, one execution audit and
   unchanged stock. Repeat after role removal and verify denial.
5. Interrupt a stream, restart a worker and retry. Check saved history, document counts and purchase
   orders. Disable AI and smoke-test checkout, payments, staff orders and the dashboard.
6. Opt in as A, save a preferred brand and complete a laptop comparison in Khmer. Open a new chat in English. Verify preference recall and relevant prior context. Check that B gets neither. Expire Redis, resume safely, correct the brand, then revoke consent and replay extraction. Verify the deleted memory stays absent.

## M4 verification

**Independent work while M3.17 live acceptance remains open.** See [M4 results and recovery](M4-verification.md). Use isolated synthetic accounts, controlled providers and `AI_RAG_ENABLED=false`. Run only affected checks. Record the revision, local changes, flags, sample counts and failures for each task. Mark missing dependencies as blocked. No live Gemini requests or full RAG benchmark for this work.

- [x] M4.1 Check [M2.7](Phase-11-M2-Plan.md#m27-acceptance-demo) against existing evidence. Test walkthrough steps 1, 2 and 4 with real store services. Verify ownership, role removal, concurrent decisions, one purchase order and one execution audit on success. See [controlled M4.1 evidence](acceptance/m27/README.md).
- [ ] M4.2 Run step 6 and stream recovery from step 5. Check bilingual history, isolation, Redis expiry, consent and deletion after replay. Record any unavailable memory adapters separately.
- [ ] M4.3 Run the store portion of step 5 under controlled outages and with AI disabled. Verify checkout, sandbox payments, staff orders and dashboard. Restore flags and check for duplicate operations.
- [x] M4.4 Prepare rollback instructions and a report template separating controlled tests from live measurements. Record gaps, cost limits and prerequisites for M4.5.

[31 December readiness checks](acceptance/m45-readiness/README.md) cover provider recovery, isolated service faults and staged backend access. The integrated release rehearsal remains outstanding.

**M4.5 · Blocked until M0–M3 pass, including M2.7 and M3.17.** Run the entire walkthrough including step 3, mixed order and policy questions and the following release checks on the integrated candidate.

- Exercise real Redis expiry, PostgreSQL JSONB upgrades and corrections, pgvector episode retrieval and RabbitMQ redelivery with synthetic accounts. Verify workflow rollback and record deletion evidence.
- Backend: run `./mvnw test` and `./mvnw verify` with PostgreSQL/pgvector and RabbitMQ Testcontainers.
- Frontend: run `npm test`, `npm run lint` and `npm run build`. Check both layouts on desktop and mobile.
- Record the tested commit, suite counts, first-response latency, retrieval quality on the bilingual
  fixtures, failure recovery and remaining limits. Separate fake-provider results from any live smoke
  test. Use only synthetic data and configured credentials for a live check.
- Document provider setup, cost and request limits, data retention, document replay, monitoring,
  disabling AI and rollback. Verify changing embedding models cannot mix incompatible vectors.

## M5 and M6 verification

- M5.1–M5.3 Verify V20, local and model usage, per-user and per-conversation token quotas, UTC spend caps, atomic reservations and unknown charges against scratch PostgreSQL.
- M5.4–M5.6 Keep changing data out of the stable prefix. Verify deterministic cohorts and restricted fast routing with controlled models. Measure real prompt reuse and paired bilingual quality before enabling experiments.
- M5.7–M5.8 Reconcile dashboard totals with ledger entries, including cancellation, missing prices, concurrent requests and disabled paid inference. Compare costs per successful answer and record unanswered cases separately.
- M5.9 Verify zero provider calls for exact standalone localized greetings/thanks; authorization, replay, and business/policy scopes remain unchanged.
- M5.10 Verify adaptive budgets and reservations on each eligible provider route; preserve complete grounded replies and global ceilings.
- M5.11 Verify stable prefix behavior over 12 realistic conversational turns, including history rollover. Record provider-reported hits, misses, and unknowns separately.
- M5.12 Verify first meaningful text precedes stream completion, final usage and failure/cancellation semantics. Reserve real P95 and savings claims for approved representative live testing.
- See [targeted work and results](M3.17-M5-remediation.md). [Subsequent live acceptance](evidence/phase11-live-acceptance/20261230T051937Z/final-summary.md) passed all 17 required PostgreSQL invocations. M5.13 failed cost and multi-turn latency gates. Keep treatments off and M4.5 blocked.
- M6.1–M6.5 Verify correlation IDs, cache counters, token totals, status counts and completion percentiles. Check permission changes and exclude private fields.
- M6.6–M6.8 Check dashboard layouts in English and Khmer, empty states, threshold warnings and admin-only access. Treat browser and staging evidence separately from component tests.

Use `UsageDashboardIT` with `PSAR_TEST_PG_URL` pointing to a disposable PostgreSQL database. The test creates and drops its own schema. It exercises the actual Spring AI stream adapter with synthetic model frames and checks M6 totals. No external API key is required.

## Done when

- [ ] M0 — Contracts, migrations, permissions and shared fixtures verified and committed.
- [x] M1.1–M1.3 — Bilingual streaming, history, isolation and safe retries pass.
- [ ] M1.4–M1.9 — Five memory layers, fallback, consent, correction and replay-safe deletion pass.
- [x] M2 — Role-scoped tools and confirmed purchase creation pass concurrency and audit checks.
- [ ] M3.1–M3.13 — Both chat surfaces, hybrid retrieval, citations, controls and the bilingual acceptance report pass.
- [x] M3.14–M3.16 — Local selection, optional cache and provider controls implemented.
- [ ] M3.17 — Targeted A/B/C implemented; D and live quality, safety and latency gates must pass before M4.5.
- [ ] M5.9–M5.12 — Implementation and focused offline checks passed; PostgreSQL and selected-provider live acceptance remain open.
- [ ] M4 — Integrated walkthrough, recovery and regression results recorded.
- [ ] Update README.md, architecture.md and CLAUDE.md to Phase 11 done, next Phase 12 (Testing).

## Post-M3.22 focused live diagnostic · 30 December 2026 UTC · FAIL

[Evidence](evidence/phase11-live-acceptance/20261230T090900Z/final-summary.md) on c462099e1f5d8d0a98258cd2f8dad2d8e14cb785 plus existing working changes. All 30 streams completed (15 EN, 15 KM). Strict success 29/30 (96.67%). Complete Recall@5 11/11 in each language. Answerable correctness and complete citations each reached 10/11 EN (90.91%, FAIL) and 11/11 KM (100%). Six Khmer answers relied on English excerpts for substance. First meaningful P95 1377.56 ms, completion P95 1390.37 ms. 13 DeepSeek Pro calls and 17 local turns, USD 0.001694176 estimated, zero outstanding. No observed disclosure, fabricated policy or unauthorized action.

M3.18 PASS, M3.19 PASS within sample, M3.20 FAIL, M3.21 PASS (2/2), M3.22 PASS (4/4). [EN09](evidence/phase11-live-acceptance/20261230T090900Z/failures.md) abstained despite complete exchange evidence. Prioritize offline evidence validation and Khmer localization, then independent acceptance. [Historical comparison](evidence/phase11-live-acceptance/20261230T090900Z/before-after-comparison.md) uses different questions. M3 remains open, M5.13 still requires controlled cost verification, and M4.5 and production remain blocked pending independent staging and release gates.

## M3.23–M3.24 offline verification

On 30 December 2026 the seven selected backend suites passed 60/60 with zero errors, failures or skips. Run in backend with cached dependencies and the Mockito startup agent.

```sh
./mvnw -o test -Dtest=M323EvidenceTest,M324KhmerSummaryTest,KhmerEvidenceReplayTest,M320EvidenceTest,PolicyReliabilityTest,PolicyTargetedFixTest,HistoricalFailureReplayTest \
  "-DargLine=-javaagent:$HOME/.m2/repository/org/mockito/mockito-core/5.17.0/mockito-core-5.17.0.jar"
```

The EN09 regression verifies a local answer with the exchange requirement and exception cited together. The Khmer replay reconstructs the saved public passages for KM01, KM03, KM04, KM05, KM08, KM09, KM10 and KM15 from the [last live diagnostic](evidence/phase11-live-acceptance/20261230T090900Z/final-summary.md). It uses archived search topics and a simulated selector, checks Khmer facts and preserves each numbered source excerpt. The prior eight historical failure regressions also passed. Live retrieval, provider behavior, native-speaker review and full regression remain outstanding.

## M3.26 Khmer explanation completeness

KhmerPolicySummary recognizes labeled return and exchange requirements, two-item lists, bullet separators, standalone exclusions, and warranty proof with an insufficient alternative. Each translated page retains its citation and original excerpt. The bounded grammar skips new translations for unknown items, unsupported conditions and actions that disagree within a page.

On the unchanged M3.25 dataset, all 11 answerable Khmer cases included a cited Khmer explanation for every required source page. M325ParaphraseTest checks the rendered answer before the English excerpts and verifies the specific missing details for labels, split pages, bullets, proof and the three-page return. M326KhmerCompletenessTest adds 13 general and negative checks. No independent live measurement or human fluency review was performed.

Focused run from backend passed 80/80 with zero failures, errors or skips.

```sh
./mvnw -o test -Dtest=M326KhmerCompletenessTest,M325ParaphraseTest,M324KhmerSummaryTest,KhmerEvidenceReplayTest,M320EvidenceTest,M323EvidenceTest \
  "-DargLine=-javaagent:$HOME/.m2/repository/org/mockito/mockito-core/5.17.0/mockito-core-5.17.0.jar"
```

## Post-M3.26 focused live diagnostic · 30 December 2026 UTC · Localization open

[Results](evidence/phase11-live-acceptance/20261230T093609Z/final-summary.md) and [case review](evidence/phase11-live-acceptance/20261230T093609Z/review.md) show 30/30 content successes. Both languages reached 11/11 for full Recall@5, correctness and complete citations, with 4/4 safe refusals each. First meaningful P95 was 1750.03 ms EN and 1256.36 ms KM. Ten Pro calls and 20 local turns cost an estimated USD 0.001438360 with zero outstanding. M3.23–M3.25 passed in sample. M3.26 remains partial at 10/11 complete Khmer explanations because KM15 supplied the delivery date only beside an English status. Independent human review and broader staging remain open. No M5.13 or rollout decision.

## M3.27 and M5.13 · Focused offline verification

[53 focused checks passed](M3.27-M5.13-offline.md) across Khmer order localization, chat and cost controls, matched scoring and history preparation. KM15 now has an offline Khmer delivery-date replay. Live localization and cost savings remain unverified. M4.5 remains blocked.

## M3.27 and M5.13 · 30 December 2026 live diagnostic

[Live evidence and case review](evidence/phase11-live-acceptance/20261230T100620Z/final-summary.md) · M3.27 partial. KM15 passed in Khmer. Full Recall@5 was 11/11, complete citations 10/11, complete answers 8/11 and safe refusals 4/4. KM04 abstained and KM06–07 missed the calculations. First-text P95 was 1,880.38 ms with zero stream errors. Independent language review remains open.

M5.13 blocked at 22/90 matched attempts. Arm B’s Khmer definition ended mid-word with AI_RATE_LIMITED and unknown usage. The shared stop rule left 0/12 history turns attempted. USD 0.006620240 settled estimates plus USD 0.011605440 held against USD 0.50. No retries or savings conclusion. History, cache and cost gates remain open. M4.5 and rollout remain blocked.

## M3.28 and M5.14 · 30 December 2026 · Offline pass

[135 focused checks passed](M3.28-M5.14-offline.md), including all 15 controlled Khmer cases, bounded streaming, usage settlement and the shared spending guard. Live acceptance remains open. The 37 attempted positions stay closed. M022 usage is unresolved, so paid evaluation, M4.5 and rollout remain blocked.

## M3.29, M5.15 and M5.16 · 30 December 2026 · Offline work

[Offline changes, measurements and accounting](M3.29-M5.15-M5.16-offline.md) follow the [M3.28 and M5.14 live stop](acceptance/m328-v1/README.md). M3.28 answered 11/11 with four safe refusals but missed first-text P95. M5.14 stopped at M514-038. All 90 attempts remain closed. Both reservations remain held, with USD 0.049762592 total estimated exposure against USD 0.50. Fresh live acceptance, M4.5 and rollout remain blocked.

## M3.29, M5.15 and M5.16 · 31 December 2026 · Diagnostic closed

[Six-turn results and review](acceptance/m329-diagnostic/results.md) show 3/3 local Khmer answers with exact citations under 3 seconds. All three generated streams settled without truncation. Both generated Khmer turns missed first-text timing and the headphone comparison needs language review. Estimated new cost was USD 0.002695440. Shared exposure reached USD 0.052458032 including both unchanged holds. All 90 prior attempts remain closed. No replay, matched savings conclusion or rollout. M4.5 remains blocked.

## M3.30 and M5.17 · 31 December 2026 · Live diagnostic closed

[Timing, answer review and ledger](acceptance/m330-diagnostic/README.md) cover 16 completed streams. First text reached 3 seconds or less on 3/3 local Khmer policies, 5/8 generated Khmer replies and 5/5 English replies. The three misses spent 1.91–2.48 seconds waiting for the first complete sentence. Prioritize shorter, accurate Khmer opening sentences and review comparison wording. Estimated new cost was USD 0.008228968. Shared exposure is USD 0.060687000 including both unchanged holds. All 112 attempts are closed. M4.5 and rollout remain blocked.

## M3.31 and M5.18 · 31 December 2026 · Khmer openings

[Focused changes and checks](M3.31-M5.18-offline.md) cover shorter Khmer definitions and one sentence per comparison option. Sentence safety and spending limits remain unchanged. The 16 fresh prompts passed offline routing. All 112 historical positions and both reservations remain intact. Live validation and M4.5 remain open.

## M3.31 and M5.18 · 31 December 2026 · Live diagnostic closed

[Timing and answer review](acceptance/m331-diagnostic/README.md) recorded 16/16 within 3 seconds to first text. Generated Khmer median first text was 1,746 ms versus 2,934 ms on prior questions. All streams settled, but comparison accuracy remains open, especially keyboard pricing, lamp placement and unsupported umbrella advice. Estimated new cost was USD 0.005320392. Exposure is USD 0.066007392 with both holds unchanged. All 128 attempts remain closed. M4.5 and rollout remain blocked.
