# PSAR Phase 11 · Shopping assistant

[Milestone plan](task/PSAR-Phase-11-Milestones.md) · [Original diagrams before the memory expansion](PSAR-Architecture.pdf) · [Original overview](PSAR-Overview.png)

**Proposed architecture** · Storefront and admin panel · English and Khmer

A customer can ask “Has my order shipped, and can I return it?” in one turn. PSAR checks the order through the customer's account and retrieves the relevant policy separately. It can show the shipping status even when no policy is available. A manager can turn a low-stock report into a purchase proposal. Only the manager's explicit decision in a private form can create an order.

This design extends [the system architecture](architecture.md) and [the Phase 11 delivery plan](task/task11.md). [V14](backend/src/main/resources/db/migration/V14__ai_chatbot.sql) defines durable history. The chat branch implements M1.1 streaming and M1.2 bounded JDBC memory through `183e5e3`. M1.3 adds [V15](backend/src/main/resources/db/migration/V15__chat_turn_recovery.sql) for recovery. The chat branch now includes a [memory implementation](task/task11.md#memory-implementation-contracts) with V16 and [V17](backend/src/main/resources/db/migration/V17__semantic_memory_jsonb.sql). V18 binds each episode to its source conversation and role and scrubs saved payloads on source deletion. The additional stores are optional and live integration checks remain open. The linked PDF and PNG predate this design.

## 1. Runtime boundaries

Keep one Spring Boot deployment. Within it, one Spring AI coordinator selects narrowly scoped functions. Java services own identity, access decisions, prices, calculations, state transitions and audit. The model can request an allowed operation and explain the result. It has no SQL, arbitrary HTTP, payment or confirmation tool.

```mermaid
flowchart TD
    U["React storefront and admin"] -->|"Authenticated POST"| G["Spring Security · actor and limits"]
    subgraph app["Spring Boot · PSAR"]
      G -->|"Chat"| C["Chat coordinator"]
      C <-->|"Authorized context"| H["Memory manager"]
      C <-->|"Minimal context"| M["Model gateway"]
      C --> T["Tool policy and argument checks"]
      T --> R["Read adapters"]
      T --> K["Policy retrieval"]
      T --> P["Proposal service"]
      R --> S["Existing domain services"]
      K --> V[("Published pgvector chunks")]
      P --> A[("Waiting proposals")]
      G -->|"Private form"| D["Decision service"]
      D -->|"Lock and verify"| A
      D -->|"Create and audit"| S
      C --> O["Validated response events"]
    end
    M <-->|"One configured provider"| L["Gemini or local Ollama"]
    O -->|"SSE"| U
    classDef control fill:#dbeafe,stroke:#2563eb,color:#172554
    classDef decision fill:#fef3c7,stroke:#b45309,color:#451a03
    classDef data fill:#dcfce7,stroke:#15803d,color:#14532d
    class G,C,T,M,O control
    class P,A,D decision
    class H,V,S data
```

PostgreSQL owns chat records, published document chunks and pending decisions. Section 3 covers the additional memory stores. Business modules expose services and DTOs. Only the AI module accesses its own repositories. RabbitMQ handles background indexing and memory extraction on separate queues. Interactive requests stay on the HTTP path.

## 2. Access and sources of truth

| Actor | Available information | Decisions |
|---|---|---|
| Anonymous | Existing public storefront only | No assistant |
| Customer | Public catalog, promotions, published public policies, own orders, points and subscription | Read only |
| Staff | Public catalog, promotions and public policies | Read only |
| Manager | Public information, approved internal documents, low stock and sales reports | Review and decide own purchase proposals |
| Admin | Manager scope | Same ownership rule, plus document management |

Staff public-only access and manager access to internal documents are proposed defaults. Stay public-only for document retrieval until the internal audience is approved. Management access does not grant access to customer conversations.

| Question | Authoritative operation | What the user sees |
|---|---|---|
| Has my order shipped? | OrderLookupService.findMine(actorId, publicId) | Status and an owned order link. Missing and foreign IDs look identical. |
| What are my rewards? | Loyalty and subscription services | Current balance and plan, refreshed each turn |
| Is this on sale? | Catalog and promotion services | Eligible products, price and promotion window |
| Can I return it? | Published policy passages | Policy with document, version and page. Avoid promising eligibility without order-specific evidence. |
| What sold this week? | Existing dashboard reporting services | Same date boundaries, currencies and revenue definitions as Phase 10 |
| What should I reorder? | Inventory service and validated product matches | Low stock and a proposed quantity for review |

**Enforce access twice.** Build the available tool list from the signed-in actor. At execution, reload current privileges, validate arguments and enforce resource ownership. Carry an immutable principal reference into asynchronous callbacks. Never take identity from a prompt or tool argument. Return 401 for missing authentication, 403 for an unavailable role and 404 for another owner's resource.

**Minimize data before generation.** Strip secrets and private data from input and allowlist fields in tool results. Keep tokens, payment details, addresses, supplier costs and raw tool payloads out of prompts, history and logs. Use opaque per-turn references for private records. Render important facts and action cards from server data. Treat model prose and documents as untrusted text, with no executable HTML or arbitrary links.

## 3. Five memory layers

A customer asks in Khmer for a laptop for Java development and later switches to English. History preserves what was said. Session state tracks the missing budget. With permission, a future chat can recall the project and the customer’s preferred brand. The catalog service still supplies current stock and prices.

| Layer | Storage and scope | What PSAR reads |
|---|---|---|
| Conversation history | PostgreSQL `chat_messages` plus a Redis cache per owner, role and conversation | Up to six recent, complete exchanges in order. Cached history expires after 30 minutes. PostgreSQL serves reloads and cache misses. |
| Session state | Redis per owner, role and conversation, 30 minutes idle by default | Intent, step, validated fields, pending question, last committed turn, workflow version and state revision. |
| Semantic memory | PostgreSQL JSONB in `ai_memory_items.semantic_data`, scoped to user and role | Explicitly saved facts and preferences, such as preferred brand, with provenance, revision and expiry. |
| Episodic memory | Separate PostgreSQL table with pgvector, scoped to user and role | Relevant summaries of earlier interactions, such as comparing Java development laptops. Never use them as policy evidence. |
| Procedural memory | Reviewed Git versions, optionally published as immutable S3 or GCS objects | Approved prompts and workflows pinned to a release. Java enforces permissions, limits and confirmations. |

```mermaid
flowchart TD
    A["Authenticated turn"] --> M["Memory manager"]
    M --> H["History and execution state"]
    H --> R[("Redis")]
    H --> P[("PostgreSQL history")]
    M --> S[("PostgreSQL JSONB preferences")]
    M --> E[("pgvector episodes")]
    M --> W["Reviewed Git workflow"]
    M --> B["Context builder"]
    T["Live business data"] --> B
    D["Authorized policy passages"] --> B
    B --> L["Spring AI"]
```

### Structured execution and context

A session can move from collecting requirements to waiting for a budget, then searching and presenting results. Save each transition with a revision check so a stale tab cannot overwrite newer work. On expiry, restore only verified state from durable records or ask for the missing field. Never infer a completed purchase from a transcript or repeat a write to reconstruct state.

Resolve the current actor and conversation owner before reading memory. Apply scope, consent, deletion and expiry filters before ranking. Treat recalled text as untrusted data. A current explicit request overrides a saved preference for that turn. Only an explicit save changes the preference. Live services settle mutable facts. Only authorized M3 documents supply policy citations.

Reserve context for approved instructions and the current request first. Include essential validated state and fresh evidence, then fit recent complete pairs, preferences and relevant episodes within the shared 8,192 estimated input tokens. Drop low-relevance episodes and older pairs first. Keep the 1,024 output limit and one 45-second deadline. Ask for clarification if essential information cannot fit.

### Saving and forgetting

```mermaid
flowchart TD
    A["Eligible completed reply"] --> B{"Memory type"}
    B -->|Explicit preference| F[("PostgreSQL JSONB")]
    B -->|Search episode| C["Summary and outbox job"]
    C --> D["RabbitMQ"]
    D --> E{"Source and consent still valid?"}
    E -->|No| X["Discard"]
    E -->|Yes| G[("Embed and save in pgvector")]
```

The reply transaction saves an explicit brand as `{"key":"preferred_brand","value":"Lenovo"}`. A unique index permits one brand per user and role. Reads use the authenticated owner, role, current consent, live source and expiry. Corrections check the record revision. Semantic recall needs no broker, embeddings or additional database credentials.

A one-turn brand request takes precedence over a saved brand without updating it. Only the supported laptop topics are embedded. The application normalizes both Khmer and English requests to safe topic descriptions. Redis state remains separate. The base prompt and approved YAML workflow ship with the backend. The default release is `product-search-v2` and the previous release remains available for rollback.

Only episodes enter the memory queue. The outbox carries a job ID. The worker ignores legacy preference jobs, rechecks authorization and revision, and deduplicates vector writes. Indexing happens after commit. Query embedding runs during opted-in retrieval and can time out without dropping saved preferences.

Make long-term recall optional and off by default. Let users inspect, correct or forget saved items. On withdrawal or deletion, block reads immediately, invalidate cached copies and clear JSONB values and remove vectors in the database transaction. Keep a deletion marker until delayed events can no longer recreate them. Preserve independently required purchase and audit records. Production retention and external processing need approval.

### Explicit product search

On the chat branch, the server reserves a turn, recognizes supported English or Khmer requests and rechecks the actor before calling existing services. Catalog and promotions use public fields. Orders, points and membership are customer-scoped. Low stock and sales require manager or admin access. Read results stream directly to the client and remain in the owned transcript for replay. Later model prompts, session slots and long-term memory exclude tool results.

A purchase request saves a 15-minute WAITING draft with the completed turn. The private review page collects unit costs separately. Confirmation locks the creator’s action, verifies active permissions and current availability, and commits the PENDING order, AI_ACTION audit and decision in one transaction. Retries return the existing outcome. Receiving remains a separate inventory operation. See the [M2 plan](task/Phase-11-M2-Plan.md).

### One message, one durable outcome

1. React uses authenticated fetch to POST text, language and clientMessageId to `/api/chat/conversations/{id}/messages`. Validate access, quotas and input before opening a stream.
2. In a short transaction lock the owned conversation, reserve a user row and a STREAMING reply, then commit. Permit one active turn per conversation. For an identical retry replay a completed result or report in-progress. Reject reuse of an ID with a changed request. Compare the sanitized, normalized input and language.
3. Assemble the five layers through the context builder. Load a bounded window of completed, currently authorized turns. On a role change start fresh context and hide prior privileged messages, titles, citations and proposals. Recheck document visibility on history reads. Exclude failed, partial and raw tool data.
4. Run the bounded tool loop outside database transactions. Require fresh service evidence for mutable facts. If a source fails, answer the supported portion and identify what could not be checked. Ask for clarification when several products or orders match.
5. Stream start, ordered delta events and optional citation or proposal events. Buffer and validate complete segments before release. Check access before releasing privileged data. Use a UTF-8 streaming decoder for Khmer. Commit the final text, references and any saved preference or episode outbox entry before sending done. On failure send error if connected.
6. On disconnect cancel generation and mark the reply INTERRUPTED. On restart recover stale STREAMING rows after the deadline and grace period. Reload saved state before retry. Use a conditional claim for retries and prevent stale workers from completing a newer attempt. V15 increments the attempt on each retry. Both completion and interruption check that revision. Reuse the original proposal ID.

**Example partial answer** — “Your order has shipped. I couldn’t retrieve the return policy, so I can’t confirm the return window.” When retrieval succeeds, the server supplies a clickable source from an authorized chunk. The model cannot invent a citation ID.

## 4. Purchase orders require a separate decision

```mermaid
sequenceDiagram
    participant U as Manager
    participant C as Chat
    participant D as Decision service
    participant I as Inventory
    participant P as PostgreSQL
    U->>C: Propose supplier, products and quantities
    C->>P: Save owned WAITING proposal with expiry
    C-->>U: Show proposal and review button
    U->>D: Review private costs and explicitly confirm
    D->>P: Begin transaction and lock owned action
    alt Already confirmed
        D-->>U: Return existing order number
    else Valid and waiting
        D->>I: Create with validated costs and actor
        I->>P: Insert PENDING order and purchase audit
        D->>P: Save CONFIRMED, order number and AI_ACTION
        D->>P: Commit transaction
        D-->>U: Return order number
    else Expired, rejected or invalid
        D-->>U: Explain why no order was created
    end
```

- Store one immutable proposal per turn. Resolve public IDs and ask about ambiguity. Changing supplier, items or quantities requires a new proposal. A typed “yes” cannot invoke the decision endpoint.
- The private React form collects unit costs and displays exact line totals before submission. Submit to `POST /api/chat/actions/{id}/confirm` over the authenticated API. Keep costs outside chat and telemetry. PurchaseOrderService.create calculates the authoritative total.
- Check current role and ownership before revealing any decision result. Under the row lock recheck status, expiry, supplier, products, quantities and costs. Reject and expiry use the same lock. A failed create or audit rolls back the transaction. A lost response can be retried safely.
- A confirmed proposal references one PENDING purchase order. Receiving remains in inventory. Chat cannot receive goods, adjust stock, cancel orders, issue refunds or modify payments.

## 5. Document publication and retrieval

```mermaid
flowchart TD
    A["Admin PDF and audience"] --> B["Validate and store private file"]
    B --> C["Save PROCESSING version and outbox event"]
    C --> D["RabbitMQ ingestion worker"]
    D --> E["PDFBox extraction with page numbers"]
    E --> F["Chunk and embed · 768 dimensions"]
    F --> G{"Complete and validated?"}
    G -->|Yes| H["Atomically publish current READY version"]
    G -->|No| I["Retry transient errors, then mark FAILED"]
    H --> J["Filter eligible versions and rank chunks"]
    J --> K["Return excerpts and page references"]
```

Validate file signature, size, page count and extraction limits. Use private object keys and clean up orphaned uploads. Send version IDs through the queue. Deduplicate by document version and chunk index. Acknowledge after durable processing. Serialize publication by document key so a late worker cannot replace a newer version. A failed update leaves the last published version visible.

Apply audience, READY, current version and embedding model filters **before** ranking. Use only approved passages above a threshold calibrated on Khmer and English questions. For scanned PDFs with no usable text, report an extraction failure. Reindex and validate a complete corpus before switching embedding models. Never combine incompatible vectors. Approve the embedding provider for the document audience before transmitting text.

## 6. Operations and release gates

The [current settings](backend/src/main/resources/application.yml) default to AI disabled, 45 seconds, 4,000 input characters, 1,024 output tokens, four tool rounds and 20 requests per minute. Enforce the timeout across the whole turn. Bound total tool calls, context tokens, concurrent streams and daily spend separately. Validate these budgets under load.

| Failure | Required behavior |
|---|---|
| Model throttles or times out | Retry transient reads only within the remaining deadline before output begins. Open a circuit breaker on sustained failure. Keep normal store navigation available. |
| Provider unavailable | Show an unavailable message. Never silently send private data to a different provider. |
| Redis unavailable | Read PostgreSQL history and ask for missing workflow fields. Never replay a decision. |
| Episode search unavailable | Keep PostgreSQL preferences available and omit episodes. If consent cannot be verified, skip personal recall and extraction. |
| Workflow missing or invalid | Use the last verified compatible release or disable that workflow. |
| Queue stalled | Keep the previous document version live. Alert on oldest pending job and dead letters. |
| AI switched off | Disable new chat, confirmation, extraction and indexing work. Keep deletion processing available. Keep checkout, payment and dashboard independent. V14 still requires pgvector at migration time. |
| Cost spike | Track tokens by model, enforce a budget and stop new generations when exhausted. Keep history available to authorized owners. |

Record request IDs, timings, tool names, error classes, token counts and model versions. Track p95 time to first visible text, completion latency, interruptions, denied calls, unsupported answers, citation accuracy and cost per completed turn. Keep high-cardinality IDs out of metric labels. Use synthetic fixtures for evaluation. Set retention and deletion rules for history, PDFs and telemetry before enabling production traffic.

### Build order and acceptance

| Gate | Evidence required before advancing |
|---|---|
| M0 · Contracts | Fresh install and V13 upgrade pass. Verify 768 dimensions, provider-off startup, API fixtures and role policy. |
| M1.1–M1.3 · Chat | Test Khmer split across network reads, reload, double send, concurrent tabs, restart and demotion. One durable reply per turn. |
| M1.4–M1.9 · Memory | Demonstrate Redis fallback, safe resume, opt-in recall, workflow rollback and deletion that survives event replay. |
| M2 · Tools | Compare answers with real services. Race confirm against confirm and reject. Verify one order at most, one execution audit on success, no stock changes and rollback on audit failure. |
| M3 · Retrieval and UI | Test mixed-language questions, fabricated citations, malicious PDF instructions, audience boundaries, duplicate delivery and failed reindexing. |
| M4 · Rollout | Run the bilingual suite with fake providers in CI and approved synthetic cases against the selected provider in staging. Verify checkout under AI failure and measure latency and cost under load. |

**Release blockers** include any cross-account disclosure, unauthorized action, duplicate order, unsupported monetary value or inaccessible citation in the acceptance suite. Review quality separately in each language. Start with read-only access, then enable manager proposals after concurrency tests pass. Use separate feature switches for staged rollout. The existing global switch is the emergency stop.

Add MCP when a second client needs the same governed tools. Split a specialist agent out only if a measured improvement on the same bilingual evaluation set justifies the extra latency and cost.
