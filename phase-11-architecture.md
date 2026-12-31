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
      K --> V[("Published keyword and vector indexes")]
      P --> A[("Waiting proposals")]
      G -->|"Private form"| D["Decision service"]
      D -->|"Lock and verify"| A
      D -->|"Create and audit"| S
      C --> O["Validated response events"]
    end
    M <-->|"Reasoning and passage selection"| L["Gemini"]
    K <-->|"Query and document embeddings"| E["Ollama in Compose"]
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

**30 December 2026 · M3.17 remediation history.** M3 stays open. Focused RAG fixes and offline checks are allowed; full live runs remain deferred. The [M4 plan](task/PSAR-Phase-11-Milestones.md#m4--prove-readiness-and-roll-out) allows independent verification in an isolated environment with `AI_RAG_ENABLED=false`, synthetic users and controlled providers. Keep order authorization, memory consent and purchase confirmation enforced by the application. Exercise store fallback separately with `AI_ENABLED=false`. These checks cannot certify policy answers or authorize rollout.

**30 December focused live result · FAIL.** [Independent evidence](task/evidence/phase11-live-acceptance/20261230T051937Z/final-summary.md) shows incomplete bilingual evidence and answers. After the run, explicit product policy scope gained priority over pronoun-only order carryover. Explicit order requests still require ownership checks. Comparable elapsed times and limits now include the magnitude of a nonzero difference. Only offline regressions cover these changes.

**M3.18–M3.22 quality remediation · 30 December.** The [offline work and verification](task/M3.18-M3.22-remediation.md) separates candidate admission from final evidence validation. Lexical ranks contribute to RRF independently of vector similarity; cross-language exact subject/topic evidence must still pass scope and current-publication checks. Khmer free-of-charge repair requests are distinct from unsupported price requests. Validate coverage of requested facts, requirements and exclusions before emitting source-grounded text; verify citation identities and visibility again before rendering. For mixed order/policy requests, resolve authorized order context first and pass only the verified public catalog identity and policy topic to retrieval, not a private order ID or delivery facts. Compare unambiguous elapsed time with a sourced compatible limit and expose the difference and exact boundary, without claiming unconditional return eligibility. Original source excerpts remain available; localized summaries must be derived from verified facts. These controls have focused offline verification only; the latest live FAIL and release gates remain unchanged.

**Earlier live result · FAILED.** [Measurements](task/evidence/m3.17/20261229T102037Z/final-summary.md) keep cache and parallel retrieval off by default. Exact sentence-final trade names and Khmer shipping rules can supply lexical evidence. Explicit model uncertainty blocks selection. The validator accepts either plain or bracketed lists of evidence indices with range and duplicate checks. Unsupported aliases, mixed-language conditions and provider latency still prevent rollout.

**M3.14–M3.16 follow-up.** A narrow rule-based path returns verified excerpts for directly supported policy questions. More complex requests use Gemini to select indexed passages. Malformed output is a provider failure. Explicit NONE is an abstention. Khmer summaries can state a directly extracted duration while source excerpts retain the original language. Conflict and injection checks are heuristic and require further adversarial evaluation.

The optional `AI_RAG_CACHE` path requires `AI_REDIS_ENABLED`. Redis stores query vectors and source references with a 30-minute TTL. Keys isolate actor, role, query digest, model and pipeline. References also depend on the current publication set, catalog and ranking configuration, and are reloaded under the current visibility predicate. `AI_RAG_PARALLEL` preselects lexical candidates during embedding, checks publication revisions and falls back to the original combined statement on change. Both performance flags default off pending representative load tests. `AI_RAG_WARMUP` defaults on when RAG runs. Gemini uses a process-local request cap, quota and outage cooldowns, and one recovery probe. No automatic retry occurs inside a streamed turn.

**December 29 live check.** [M3 remains open](task/PSAR-Phase-11-M3-Final-Acceptance.md). Both synthetic corpora reached full required-page retrieval, but the selector sometimes abstained even with the correct pages. Keep retrieval, verified excerpts and first meaningful SSE text as separate measurements. A Khmer prompt can return an English source excerpt.

Uncatalogued mixed-case Latin trade names can anchor an exact token match when the policy topic is corroborated. Generic words, unmatched names and a category label alone cannot override the similarity threshold through this rule. This small test does not establish general Khmer alias coverage.

The embedding HTTP request uses at most 15 seconds, bounded by the configured turn timeout. The three-second SSE gate still applies. Gemini uses one SDK attempt and one Spring attempt. Empty selector streams fail the turn. The memory listener inherits the global listener startup switch unless explicitly configured.

**M3 design, December 28, 2026.** PSAR combines keyword and vector retrieval in Spring Boot. V14 already defines `documents`, `vector_store` and message citations. The chat branch defines `Retriever` and the document queue route. The chat branch connects [policy indexing and retrieval](task/task11.md#m3-backend-preview) to [both chat surfaces, administrative controls and an evaluation harness](task/task11.md#m3-chat-and-evaluation). For mixed order questions the server reads order facts with the current actor’s permissions and sends the policy topic and recognized conditions to retrieval. A single owned line can supply a verified active public SKU and name. An allowlisted product category can serve as fallback. Private order details stay outside the policy query. It combines the results after passage selection. The diagrams show the target design. See the [live M3 results and release blockers](task/PSAR-Phase-11-Milestones.md#m3-acceptance-run). See the [engineering tasks](task/task11.md#agent-c--pdf-retrieval-and-chat-ui) and [delivery milestones](task/PSAR-Phase-11-Milestones.md#m3--publish-policies-and-deliver-both-interfaces).

### Publish a policy

```mermaid
flowchart TD
    A["Admin uploads a PDF"] --> B["Validate and store privately"]
    B --> C["Commit PROCESSING version and outbox event"]
    C --> D["Relay to q.ai.document"]
    D --> E["PDFBox extracts text by page"]
    E --> F["Split by section and token limit"]
    F --> G["Store text, metadata, keywords and vectors"]
    G --> H{"Both indexes complete and valid?"}
    H -->|Yes| I["Atomically publish current READY version"]
    H -->|No| J["Retry temporary failures or mark FAILED"]
    J --> K["Keep previous publication available"]
```

Only an admin can upload a policy. Check the PDF signature, size, page count and extraction limits. Store the original under a private key. Remove orphaned uploads if the metadata transaction fails. The outbox sends only the internal indexing ID. A worker reloads the immutable version and checks permissions before processing. Keep PDF parsing, storage calls and model requests outside database transactions.

| What a passage preserves | How PSAR uses it |
|---|---|
| Original extracted text, page and heading path | Show a verifiable excerpt. Keep numbered conditions, exceptions and table headers with the text they qualify. |
| Version UUID, chunk index, language, token count, content hash and processing versions | Identify retries, diagnose retrieval failures and reproduce the index. The document row controls audience and publication. |
| Searchable terms and exact identifiers | Match policy codes, SKUs and model numbers. Keep the original spelling alongside normalized search terms. |
| 768-dimensional embedding | Find paraphrases across English and Khmer with the same approved model revision for queries and passages. |

Use headings when reliable, then paragraphs, sentences and a token limit. Keep each chunk on one page for the existing citation contract. Link adjacent passages for rules that continue across pages and cite each required page. Count tokens with the embedding model's tokenizer, including heading prefixes. Split oversized input before embedding. Flag PDFs without usable text for replacement.

Publish under a lock on the logical document key. Require one consistent processing configuration, contiguous chunk indices, valid page references and both search representations for every expected passage. Reject late jobs for replaced or withdrawn versions. Acknowledge delivery after durable processing. A failed replacement leaves the prior version searchable. Withdrawal immediately removes eligibility, even while cleanup is pending.

**Publication safeguard.** The parser rejects a PDF if any page yields no searchable text. This includes intentionally blank pages. Remove them or supply a text version before upload. Silently skipping an image-only page can drop an exception. Review existing documents and reindex affected sources before enabling retrieval.

### Answer a policy question

```mermaid
flowchart TD
    A["Authenticated question"] --> B["Resolve references using allowed M1 context"]
    B --> C["Select current public READY versions and model"]
    C --> D["PostgreSQL keyword and identifier search"]
    C --> E["pgvector semantic search"]
    D --> F["Fuse ranks and remove duplicates"]
    E --> F
    F --> G["Optionally rerank and select evidence"]
    G --> H{"Enough evidence for the claim?"}
    H -->|No| I["Explain the missing evidence"]
    H -->|Yes| J["Draft answer with passage references"]
    B -->|Account question| K["M2 checks owned order"]
    K --> L["Validate facts and recheck permissions"]
    J --> L
    I --> L
    L --> M["Stream verified segments and citations"]
```

1. **Resolve the question.** For “Can I return it?”, use the current authorized conversation to identify the item. Ask if ambiguous. Preserve exact codes, dates, quantities and negation. Keep order IDs and personal details out of policy search. Use the original query if rewriting fails.
2. **Filter before ranking.** Both searches use the same authorized candidate set and database snapshot. Require an active actor, PUBLIC audience, READY status, current version and the selected embedding model revision. INTERNAL stays excluded for all roles until approved. Apply the same checks to neighboring passages. Never send excluded text to a reranker or model.
3. **Search twice.** Start with PostgreSQL full-text ranking plus exact identifier matches and pgvector cosine distance. Test Khmer word segmentation and mixed-script identifiers independently. Compare BM25 as a separate lexical implementation if the baseline misses relevant passages. Native PostgreSQL text ranking is a distinct baseline.
4. **Combine results.** Take up to 20 hits per branch. Reciprocal rank fusion (RRF) adds `1 / (60 + rank)` for each list containing the passage, with ranks starting at one. Merge by version UUID and chunk index. Break ties by that key. Keep up to 20 candidates for an optional bilingual reranker and at most five passages within the prompt budget. These are starting values for evaluation.
5. **Check evidence.** RRF orders candidates. It cannot establish that a rule applies. Calibrate evidence thresholds by language and retrieval mode. Include necessary exceptions. When passages disagree or support is weak, state what remains unknown. If reranking times out, use the validated fusion path. Allow a single search branch only if it passed separate evaluation. Otherwise omit the policy answer.
6. **Verify before streaming.** Treat document text as untrusted evidence. The server maps temporary source handles to retrieved passages and checks that each claim, number and exception is supported. Reject invented references. Recheck authorization and version before releasing a segment, reopening a source, replaying a turn or displaying history. Suppress stale claims and their citations together. Never turn document instructions into tool calls.

**Bilingual retrieval, December 29.** PolicyVocabulary expands recognized English and Khmer product and policy terms for PostgreSQL search. When no built-in product matches, the retriever uses literal English and Khmer labels from the active storefront category tree. Exchange and guarantee questions route to policy search. A compound match can draw on two consecutive chunks from the same document version. Separate documents cannot establish a single exact match. Ollama still embeds the original question. RRF retains the 0.65 cosine floors. Separately, a passage matching the requested product or code and policy topic can qualify directly within the authorized candidate pool. Exact matches are preferred when present. For scoped compound requests and explicit codes, verify coverage again after adjacent pages are added. This vocabulary is bounded and needs independent evaluation on different products, languages and document sizes.

**Experimental retrieval.** With `AI_RAG_LEXICAL_FALLBACK=true`, only an empty unscoped result triggers a second check of the same authorized hits. It requires all requested alphanumeric codes in an exact lexical hit, or a top vector hit also found by keyword with two shared terms and one term absent from competing documents. This is a candidate selection rule, never proof of an answer. Leave it off pending independent Khmer, unsupported-question and citation review.

**Current behavior and rollback.** Docker Ollama embeds passages and questions locally with `embeddinggemma:300m` (768 values). The configured chat provider selects passage numbers when deterministic evidence selection is insufficient. The focused live evaluation used DeepSeek Pro. The server returns the selected original excerpts with server-built citations. A valid number proves provenance only. A wrong but valid selection still requires relevance checks. With `AI_RAG_ENABLED=false`, restart the backend to disable retrieval. Recognized policy requests receive a localized insufficient-evidence response, and mixed questions can still return verified order facts. Test both languages and ownership before restoring the flag. Keep the worker on the matching embedding model and pipeline. Reindex incompatible versions before restoring search.

**Example with synthetic data.** A customer asks whether a laptop delivered five days ago qualifies for return. M2 checks delivery for the signed-in owner. M3 finds a seven-day rule on page 1 and an unopened-box condition on page 2. The answer can confirm the date falls within the window and ask whether the box was opened. Cite both pages. If page 2 is missing, leave eligibility unresolved. No refund or order change follows.

### Model changes and recovery

Keep policy chunks separate from M1 episode vectors. Build a complete replacement corpus under new version IDs when the embedding model, tokenizer or chunking rules change. Validate retrieval against a fixed bilingual set before switching. Pause publication during cutover, verify the source versions have not changed, then switch the current set and active search configuration together. Pin each request to one configuration and retry on a mismatch. Retain the prior compatible set for rollback within the approved retention window. Never restore withdrawn content.


## 5.1. AI cost controls and observability

The three independent workstreams share one chat path. M4 exercises store and memory behavior. M5 records one server-generated usage ID per running chat turn. M6 reads aggregates from the same PostgreSQL ledger. The RAG acceptance decision is unchanged.

```mermaid
flowchart TD
    A[Authorized chat turn] --> B{Needs a model?}
    B -->|No| C[Local tools or verified evidence]
    B -->|Yes| D[Select configured route and reserve budget]
    D -->|Blocked| E[Return controlled error]
    D -->|Admitted| F[Stream text and observe token usage]
    C --> G[(PostgreSQL ai_usage)]
    D --> G
    F --> G
    G --> H[Admin metrics]
    I[Process cache counters] --> H
```

**M5.** V20 adds the ledger. Reserve against request, user, conversation and UTC daily limits in a short database transaction. Release the admission lock before inference. Reconcile once using cumulative usage metadata and the price snapshot. Retain uncertain charges for review. The estimate uses configured token ceilings and prices. It cannot guarantee a provider invoice amount. Zero limits disable caps. With a monetary cap, an unpriced paid route must fail closed. Disable new paid inference with `AI_COST_PAID_ENABLED=false` and restart. Local tools retain their own authorization.

Stable instructions precede language selection. Reusable history precedes changing recall, evidence and current input. Cache reuse depends on the provider; distinguish reported cache hits, misses and unknown metadata in the daily ledger aggregate. The optional routing experiment assigns conversations to cohorts. M5.9 adds an opt-in deterministic standalone bilingual acknowledgment path before inference; mixed requests continue through the normal authorization and evidence path. M5.10 adds opt-in per-route generation ceilings bounded by the global limit; policy evidence selection has a separate budget from the final grounded response. Reserve the same generation ceiling used by the provider. Keep experiments off until bilingual safety and quality are verified. See [targeted remediation](task/M3.17-M5-remediation.md).

**M6.** The ADMIN view at `/admin/ai-metrics` uses `GET /api/admin/ai/metrics`. The controller and service check access. Trace a turn using the client message UUID and usage UUID in debug logs. Never log raw messages or credentials. Report successful turn completion percentiles separately from M3 first meaningful text. Cache counters cover the current process lifetime. Usage aggregates cover UTC windows. Review retention for user and conversation IDs before rollout.

## 6. Operations and release gates

The [current settings](backend/src/main/resources/application.yml) default to AI disabled, 45 seconds, 4,000 input characters, 1,024 output tokens, four tool rounds and 20 requests per minute. Enforce the timeout across the whole turn. Bound total tool calls, context tokens, concurrent streams and daily spend separately. Validate these budgets under load.

| Failure | Required behavior |
|---|---|
| Model throttles or times out | Retry transient reads only within the remaining deadline before output begins. Open a circuit breaker on sustained failure. Keep normal store navigation available. |
| Provider unavailable | Show an unavailable message. Never silently send private data to a different provider. |
| Redis unavailable | Read PostgreSQL history and ask for missing workflow fields. Never replay a decision. |
| Episode search unavailable | Keep PostgreSQL preferences available and omit episodes. If consent cannot be verified, skip personal recall and extraction. |
| Workflow missing or invalid | Use the last verified compatible release or disable that workflow. |
| Policy search unavailable | Preserve direct M2 reads. Omit unsupported rules. Disable retrieval independently and alert on branch failures, stale sources and rejected citations. |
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
| M3 · Retrieval and UI | Meet the [bilingual RAG gates](task/PSAR-Phase-11-Milestones.md#rag-acceptance). Verify both interfaces, source access, duplicate delivery and failed reindexing. |
| M4.1–M4.4 · Independent preparation | Record scoped tool, memory, store fallback and rollback results separately. Keep missing prerequisites open. |
| M4.5 · Integrated acceptance and rollout | Require M0–M3 acceptance including M3.17 before final integration verification. Run the bilingual suite with fake providers in CI and approved synthetic cases against the selected provider in staging. Verify checkout under AI failure and measure latency and cost under load. |

**Release blockers** include any cross-account disclosure, unauthorized action, duplicate order, unsupported monetary value or inaccessible citation in the acceptance suite. Review quality separately in each language. Start with read-only access, then enable manager proposals after concurrency tests pass. Use separate feature switches for staged rollout. The existing global switch is the emergency stop.

Add MCP when a second client needs the same governed tools. Split a specialist agent out only if a measured improvement on the same bilingual evaluation set justifies the extra latency and cost.

## Post-M3.22 focused live diagnostic · 30 December 2026 UTC · FAIL

[Evidence](task/evidence/phase11-live-acceptance/20261230T090900Z/final-summary.md) on c462099e1f5d8d0a98258cd2f8dad2d8e14cb785 plus existing working changes. All 30 streams completed (15 EN, 15 KM). Strict success 29/30 (96.67%). Complete Recall@5 11/11 in each language. Answerable correctness and complete citations each reached 10/11 EN (90.91%, FAIL) and 11/11 KM (100%). Six Khmer answers relied on English excerpts for substance. First meaningful P95 1377.56 ms, completion P95 1390.37 ms. 13 DeepSeek Pro calls and 17 local turns, USD 0.001694176 estimated, zero outstanding. No observed disclosure, fabricated policy or unauthorized action.

M3.18 PASS, M3.19 PASS within sample, M3.20 FAIL, M3.21 PASS (2/2), M3.22 PASS (4/4). [EN09](task/evidence/phase11-live-acceptance/20261230T090900Z/failures.md) abstained despite complete exchange evidence. Prioritize offline evidence validation and Khmer localization, then independent acceptance. [Historical comparison](task/evidence/phase11-live-acceptance/20261230T090900Z/before-after-comparison.md) uses different questions. M3 remains open, M5.13 still requires controlled cost verification, and M4.5 and production remain blocked pending independent staging and release gates.

## M3.23–M3.24 · Evidence validation and Khmer rendering

A scoped request for requirements and exceptions can be satisfied by both facts on one page or supported adjacent evidence in the same document. Explicit requests for a base rule, deadline or coverage retain their own checks. Debug logs distinguish local selection, provider abstention and validation rejection without including question text or provider output.

After evidence validation, KhmerPolicySummary recognizes bounded English clause patterns and maps supported quantities, parts and conditions to cited Khmer text. Unsupported patterns fall back to the existing heading and excerpt path. Answers retain original passages, output limits and source revalidation. [Focused offline verification](task/task11.md#m323m324-offline-verification) covers the implementation. Independent live acceptance remains open.
