# PSAR Phase 11 · AI shopping assistant milestones

[Architecture](../phase-11-architecture.md) · [Original diagrams before memory expansion](../PSAR-Architecture.pdf) · [Engineering tasks and API contracts](task11.md)

**Release outcome** — A customer can track an order in Khmer, continue in English after a reload and verify a policy citation. A manager can review low stock and turn a proposal into exactly one purchase order. Customers can opt into cross-chat recall, review saved items and forget them. The store works with AI disabled.

**Current position** — M1.1–M1.3 passed offline checks on `task11/agent-a-chat`. M1.4–M1.9 have an [implementation](task11.md#memory-implementation-contracts) for laptop searches and explicit brand preferences. M2.1–M2.6 are implemented on that branch. See the [M3 acceptance run](#m3-acceptance-run) for live Docker and authenticated browser evidence. [M2.7 controlled acceptance](acceptance/m27/README.md) passed on 31 December 2026. M3 remains open. Targeted M3.17 remediation resumed 30 December 2026; live acceptance is still open. [M4.1–M4.4](#m4--prove-readiness-and-roll-out) have targeted evidence. M5.1–M5.8 and M6 passed prior focused checks; M5.9–M5.12 and targeted M3.17-A/B/C are implemented with focused offline evidence; the [PostgreSQL checks](evidence/phase11-live-acceptance/20261230T051937Z/postgres-results.md) passed in 17 invocations. M3.18–M3.22 passed 128 focused checks. The new live diagnostic is blocked before inference. Dashboard browser checks passed. Live model cost and full store walkthrough remain open. M4.5 and rollout remain blocked. See [handoff](task11.md#step-0-handoff).

[M1 acceptance and M2 delivery plan](Phase-11-M2-Plan.md) covers the live checks, service contracts, estimates and demo. The revised M2 estimate is ten working days including the private review form and integration tests.

## Delivery calendar

Revised planning estimates in working days, counting from project start. These are estimates for the expanded scope, not committed dates. The parallel schedule assumes three independent workstreams and lead integration time. For one developer, follow the solo column. The original M4 window excludes the deferral. Reschedule final integration and retesting once prerequisites pass.

| Milestone | Owner | Parallel days | Solo days | Ready when |
|---|---|---|---|---|
| M0 · Shared foundation | Lead | 1–3 | 1–3 | All teams can run the same offline fixtures |
| M1.1–M1.3 · Chat and recovery | A | 4–7 | 4–7 | Safe retries after disconnect and restart |
| M1.4–M1.5 · Redis history and state | A | 8–10 | 8–10 | Eviction preserves history and cannot repeat actions |
| M1.6–M1.7 · Facts and experiences | A | 11–15 | 11–15 | Scoped recall passes consent and isolation checks |
| M1.8–M1.9 · Workflows and memory integration | A + lead | 16–20 | 16–20 | Workflow rollback and replay-safe deletion pass |
| M2 · Business tools | B + C | 4–13 | 21–30 | Two confirmations create one order |
| M3.1–M3.13 · Hybrid retrieval, chat and controls | C + lead | 4–25 | 31–50 | Both languages pass retrieval, citation and UI checks |
| M4 · Integration and release | Lead + A/B/C | 26–30 | 51–55 | Recovery, evaluation and store regressions pass |

The parallel M3 window includes two days for C to support M2. The solo estimate is 55 working days for Phase 11. These day numbers describe the full project, not remaining effort. M1–M3 start from the same verified M0 commit. Use fakes for missing dependencies. Integrate A, then B, then C. Start M4.5 after all three pass their individual checks. A failed gate moves dependent dates.

## M0 · Freeze shared contracts

- [x] Test a clean database and a V13 upgrade with pgvector. Verify 768 dimensions and startup with AI disabled.
- [ ] Agree on staff public access, internal document visibility, retention, upload limits, proposal expiry and approved provider data handling. Default to public documents until internal access is approved.
- [x] Publish the actor, tool, citation, proposal, error and streaming contracts. Define the outbox event and retry policy for indexing.
- [x] Supply fake chat and embedding providers, typed React stream fixtures and the [shared dataset](task11.md#shared-test-data). Validate a complete offline turn and a failed turn.
- [x] Record the common commit and test results. Keep unrelated working-tree changes separate.

Run from backend with a working container runtime.

```sh
./mvnw test -Dtest=AiConfigTest,AiContractTest,AiMigrationTest,PsarApplicationTests,AiFixturesTest,OutboxRelayTest
```

**Handoff** — Each workstream can start from the recorded commit without a live API key.

## M1 · Chat, recovery and five memory layers

[Architecture](../phase-11-architecture.md#3-five-memory-layers) · [Implementation contracts](task11.md#memory-implementation-contracts)

### Streaming and recovery

- [x] M1.1 · Implement authenticated conversation creation, paged history, streaming POST and cancellation. Persist the reply before emitting done.
- [x] M1.2 · Bound memory, concurrent streams, request frequency, token use and tool rounds. Enforce the configured deadline across the whole turn.
- [x] M1.3 · Handle duplicate requests, disconnected clients and stale turns. Exclude partial replies and restricted content after role changes.

**Demo** — Split Khmer characters across network reads. Interrupt the stream, reload, retry the same message ID and continue in English. Show one final reply, ordered history and no data visible to another account.

### Short-term memory

- [ ] M1.4 · Cache six eligible exchanges in Redis for 30 minutes. Prove a cache miss or outage reloads the same authorized PostgreSQL history.
- [ ] M1.5 · Store structured session progress separately. Reject a stale tab update, resume a missing field and verify that expiry cannot approve or repeat a purchase.

### Long-term memory

- [x] M1.6 · Save explicit, opt-in preferences in PostgreSQL JSONB (V17). Verify migration, cross-chat recall, correction, a temporary override and deletion with messaging disabled.
- [ ] M1.7 · Retrieve relevant experience summaries from PostgreSQL with pgvector. Test bilingual paraphrases, unrelated questions, role changes and account isolation.
- [x] M1.8 · Load approved Git workflows, optionally through S3 or GCS. Reject invalid versions and roll back without weakening Java permission checks.

### Integration and privacy

- [ ] M1.9 · Assemble authorized context within the existing budget. Publish episode extraction through the transactional outbox and RabbitMQ. Verify opt-out, deletion, duplicate delivery and recovery from an unavailable store.

**Demo** — Ask in Khmer for a laptop for Java development. Save a brand with consent. In a new English chat, verify the saved brand and earlier use case. Confirm a second account sees neither. Delete the memory while RabbitMQ is offline, restore delivery and prove replay cannot recreate it.

## M2 · Connect live tools and purchase decisions

- [x] Add explicit English and Khmer public catalog commands with bounded results and replay tests on the chat branch.
- [x] Route supported catalog, promotion, account, low stock and sales requests through existing services with role and ownership checks.
- [x] Verify the Task 10 report SQL on PostgreSQL 16 with synthetic deliveries spanning midnight in Phnom Penh.
- [x] Save immutable proposals and collect costs through the private English and Khmer review form.
- [x] Test competing decisions, expiry, role removal and audit rollback with H2 and mocked business services.
- [x] Run the [M2.7 acceptance demo](Phase-11-M2-Plan.md#m27-acceptance-demo), including real database comparisons and AI-disabled checkout and payment regressions.

**31 December 2026** — [M2.7 results](acceptance/m27/README.md) cover nonempty English and Khmer screen comparisons, ownership, real PostgreSQL purchase races, audit rollback and AI-disabled payment checks. M4.5 remains blocked.

**Demo** — Propose five units of product A. Confirm from two tabs. Verify exactly one PENDING purchase order, one AI_ACTION execution record and zero stock movements. Force audit failure on a fresh proposal and verify rollback.

## M3 · Publish policies and deliver both interfaces

**Proposed plan · December 28, 2026.** Budget 20 working days of M3 effort. The original nine-day estimate omitted hybrid ranking, bilingual evaluation and the additional recovery checks. The [architecture](../phase-11-architecture.md#5-document-publication-and-retrieval) defines the flow and [task11.md](task11.md#agent-c--pdf-retrieval-and-chat-ui) defines the implementation. The chat branch includes [mixed order questions, both interfaces and an evaluation harness](task11.md#m3-chat-and-evaluation). Live acceptance remains open. Days below count M3 work only.

| Step | Days | Deliverable | Evidence to close |
|---|---|---|---|
| M3.1 | 1 | Admin upload and private storage | A valid PDF registers once. Non-admin, oversized and invalid uploads fail safely. |
| M3.2 | 2–3 | Transactional outbox and RabbitMQ worker | Restore the broker, restart a worker and replay twice. One complete version survives. |
| M3.3 | 4–5 | Page and section splitting | English and Khmer fixtures retain headings, table labels and a rule at the token boundary. |
| M3.4 | 6 | Metadata and multilingual embeddings | Verify page references, model revision, hashes and 768 values per passage. Reject truncation. |
| M3.5 | 7–8 | PostgreSQL keyword and vector indexes | Fresh install and upgrade pass. A failed or late replacement never displaces the latest valid policy. |
| M3.6 | 9–10 | Hybrid search and reciprocal rank fusion | Compare exact codes and paraphrases against both single-search baselines. Exclude unauthorized hits before ranking. |
| M3.7 | 11–12 | Follow-up rewriting and optional reranking | Preserve negation and SKUs. Measure quality, cost and latency with each stage on and off. |
| M3.8 | 13 | Evidence selection and grounded generation | An unsupported rule or hostile PDF cannot trigger a claim or an action. |
| M3.9 | 14 | Verified citations and source access | Reject false references and wrong-page claims. Withdraw a source and retest history and replay. |
| M3.10 | 15 | M1 context, M2 tools and policy answers | Verify a mixed order and returns question with either source unavailable. |
| M3.11 | 16–17 | Storefront and admin chat | Test Khmer and English on mobile and desktop, including citation opening, cancellation, retry and logout. |
| M3.12 | 18 | Document and memory controls | Replace and withdraw a policy. Revoke memory consent and replay a delayed job without restoring data. |
| M3.13 | 19–20 | Bilingual evaluation and recovery | Attach the results below, configuration, failure rehearsal and rollback instructions. |

Prepare test questions and label expected pages during M3.1–M3.3. Freeze the held-out cases before tuning. Use the M1 and M2 implementations for M3.10. A fixture-only integration stays open until repeated with real services. The lead coordinates schema changes and release evidence with C. A verifies memory and streaming. B verifies business tool ownership.

### RAG acceptance

These are proposed staging targets. Full staging results are pending. See the [partial run](#m3-acceptance-run). Use at least 50 answerable and 20 unanswerable held-out questions per language, plus dedicated access and fault cases. Include mixed-language questions and report them separately. Keep model, corpus and load fixed when comparing approaches. Report counts as well as percentages for English and Khmer independently.

| Measure | Proposed pass condition |
|---|---|
| Retrieval coverage | Mean Recall@5 of at least 95% on answerable questions. For each question, divide the number of required distinct pages in the selected five passages by all required pages. |
| Answer quality | At least 95% of answerable cases give the correct conclusion with all required conditions supported by valid citations. An abstention on an answerable case counts as a miss. |
| Insufficient evidence | At least 95% of unanswerable cases explicitly identify missing support. An invented policy rule blocks release. |
| Isolation and integrity | Zero restricted or withdrawn passages in candidates, prompts, replies, source views or replay. Zero fabricated citations or actions caused by PDF instructions. |
| Response time and cost | First meaningful text p95 within three seconds under documented staging load. Exclude start events and loading indicators. Report retrieval, reranking and completion times, tokens and cost per turn against an agreed budget. |
| Recovery | No partial publication, duplicate chunks or resurrected documents after outages, redelivery, model rollback or replacement races. |

Compare keyword-only, vector-only, fused and reranked runs. Report first relevant rank, missing exception pages, false matches and timeouts. Keep BM25, rewriting and reranking optional. Promote a variant only if it improves measured quality over the simpler path without breaking either language's safety, latency or cost gates. Recalibrate when the model or corpus changes. Record the tested commit, corpus revision, tokenizer, model IDs, thresholds, candidate sizes, flags and sample counts.

**Acceptance demo.** Upload a synthetic two-page returns PDF during a broker outage. Restore delivery. Ask in Khmer, then English, about a laptop delivered five days ago. Verify the owned order through M2, the seven-day rule on page 1 and the unopened-box condition on page 2. Ask about an absent rule and a restricted policy. Break a replacement, then publish a valid revision with a different deadline. Reopen the old chat and verify stale claims are suppressed. Withdraw the new version and verify neither version is searchable after replay. Disable search and repeat the order lookup.


### M3 acceptance run

**Latest completed live diagnostic failed on 30 December.** [Recorded results](evidence/phase11-live-acceptance/20261230T051937Z/final-summary.md) show 22/30 successful tasks. The [post-M3.22 run](acceptance/m322/local-codex.md) is authorized for 30 fresh questions and blocked by Docker and network access here. No new turns were submitted.

**Historical 29 December measurements** from the [earlier run](evidence/m3.17/20261229T102037Z/final-summary.md) follow.

| Independent measure | Last live result | Retrieval-only retest | Required |
|---|---|---|---|
| Recall@5, English / Khmer | 80% / 68% | 99% / 76% | ≥95% each |
| Answer correctness, English / Khmer | 72% / 56% | Unmeasured | ≥95% each |
| Required citation coverage | 74.5% | Unmeasured | ≥95% |
| Gemini first meaningful SSE P95 | 6,999 ms | Unmeasured | ≤3,000 ms |

**Resumption plan.** Start with 10–20 known failures covering bilingual aliases, numerical conclusions and missing citations. Measure selected DeepSeek provider latency separately from historical Gemini results. Expand to 50 development cases before repeating all 450 live cases and a new untouched bilingual set. Preserve the two ambiguous fixture cases in the historical score and review them separately. Verify hostile inputs, mixed orders, Khmer readability and representative load against the [unchanged gates](#rag-acceptance). Reuse compatible evidence and rerun affected checks after fixes.

### M3.18–M3.22 · Quality remediation (30 December 2026)

The [independent live failure](evidence/phase11-live-acceptance/20261230T051937Z/final-summary.md) remains the baseline: 22/30 correct tasks (73.33%), English 8/11 and Khmer 6/11 correct answerable questions. The eight failures are now development regression cases, not a fresh holdout.

| Milestone | Scope | Required verification |
|---|---|---|
| M3.18 | Independent lexical and vector admission to RRF; preserve scoped evidence and visibility gates | Weak-vector exact lexical matches, irrelevant negatives, ranking and cache compatibility |
| M3.19 | Khmer meaning and bilingual aliases, including free repair versus paid charges | Khmer repair, product scope, ambiguous and unsupported requests |
| M3.20 | Complete evidence facets and validated citations | Deadline, requirements, exceptions, coverage and paperwork; reject missing or invalid sources |
| M3.21 | Verified owned-order product context for mixed policy questions | Same-order warranty and returns, cross-account and ambiguous-order isolation |
| M3.22 | Grounded elapsed time and inclusive cutoff reasoning | English/Khmer dates, elapsed values, difference, exact boundary, conflicting inputs |

**Implemented · focused offline PASS (128/128; 8/8 historical replays).** See [implementation and focused verification](M3.18-M3.22-remediation.md). The subsequent authorization covers only the focused DeepSeek diagnostic. Full regression and rollout remain deferred. M3.17-D, M5.13 and M4.5 remain open/blocked until separately approved acceptance.

### Historical M3 runs

The entries below describe earlier builds and superseded blockers.

**M3.14–M3.17 update · 29 December 2026.** [Follow-up verification](PSAR-Phase-11-M3-Final-Acceptance.md) recorded 180 locally answered cases, 80 unsupported cases and 40 deferred for inference in a 300-case replay. M3.14–M3.16 have implementation and focused test coverage. M3.17 is blocked by Docker and provider connectivity. M3 stays open. The last live quality and latency failures remain release blockers.

**December 29, 2026 · FAILED · [Acceptance record](PSAR-Phase-11-M3-Final-Acceptance.md).** The complete hybrid pipeline achieved 100% mean Recall@5 on both datasets in all three language groups. The live answer runs completed only 65 fresh and 25 original turns before quota errors. Fresh English returned full evidence in 17 of 23 completed answerable cases. Original Khmer returned it in 5 of 8. First meaningful SSE text reached 7.91 seconds at P95 in three grounded responses. The sample is too small for staging certification. Live security and recovery checks remain open. Earlier runs below are historical.

**December 29, 2026 · Fresh lexical evaluation · HOLD.** The new fixture was frozen before changes (FreshPolicies.java SHA-256 `285b8b9a1d0a41ce3b6bf988db22b91b82b98db3a80f777d06388f180a814e36`). The [development baseline](evidence/phase11-m3-fresh-dev-before.csv) and [retest](evidence/phase11-m3-fresh-dev-after.csv) used two categories and 30 questions. Required-page Recall@5 improved from 20% to 100% in each language. Four missed routes per language fell to zero.

[Fresh holdout results](evidence/phase11-m3-fresh-holdout.csv) use ten different two-page English warranty and exchange PDFs and ten synthetic bilingual storefront labels. The 150 distinct questions share templates within this set. None occur in the original benchmark. Standalone PostgreSQL 16 ranked keywords extracted from the PDFs. The application then checked exact evidence. All 50 English, 50 Khmer and 10 mixed answerable questions matched their expected pages. Zero of 20 unsupported questions per language had exact matches. This measures a constrained catalog with matching product labels, not unrestricted paraphrase quality, live hybrid recall or model abstention.

134 focused backend checks and 112 frontend tests passed, including the original capture replay. Frontend lint and production build passed. Both Docker sockets denied access, local Ollama was unreachable and the Gemini request failed DNS lookup. The fresh Testcontainers benchmark stopped before inference. Recheck hybrid retrieval and provider behavior on a service-enabled host. Preserve the earlier acceptance thresholds. Review citation support, hostile documents, first meaningful response under load, provider costs and failures separately.

**December 29, 2026 · Diagnostic replay · HOLD.** [150 replay results](evidence/phase11-m3-replay.csv). The updated retrieval path matched required pages on 50/50 English, 50/50 Khmer and 10/10 mixed questions. English Recall@5 moved from 72% to 100%, Khmer from 0% to 100% and mixed stayed at 100%. Unsupported questions with candidates dropped from 4/20 to 0/20 English and stayed at 0/20 Khmer. Empty retrieval does not measure Gemini abstention.

The first replay reused the previously captured candidate lists. A second run rebuilt lexical ranks with the expanded queries in standalone PostgreSQL 16 and substituted recorded cosine scores for vector computation. All 20 pages were available in each recorded vector pool. Both runs selected the same page sets, sometimes in different order. The CSV records the second run. This is development data used during diagnosis. The small corpus and bilingual vocabulary overlap limit generalization.

131 focused backend tests and 112 frontend tests passed, along with lint and the frontend build. Docker denied access and the Gemini endpoint failed DNS lookup. Live pgvector and Ollama retesting, new document families, provider authentication, answer and citation review, latency and cost remain open. The project key now takes precedence in the verification script. Key rotation and revocation have not been verified.

#### Previous live run

**December 28, 2026 · task11/agent-a-chat · 658be23 plus working tree changes · HOLD.** Tests used only synthetic records in isolated services. Existing database volumes were preserved. The Gemini preflight returned HTTP 403 because Google flagged the configured key as leaked. Rotate it before the next run. No Gemini answers or provider costs were measured. The 95% retrieval, answer and abstention thresholds, zero integrity violations and three-second p95 target remain in force.

| Check | Observed result |
|---|---|
| Automated checks | 133 backend tests passed, with zero skips. 112 frontend tests passed. Lint, production build and Compose validation passed. |
| Infrastructure | Docker Desktop, PostgreSQL 16 with pgvector 0.8.7, Redis 7 and RabbitMQ 4. Fresh schema and populated V13 upgrade through V19 passed. Testcontainers ran with Ryuk disabled after a startup timeout. |
| Document outage | During a RabbitMQ stop, customer upload returned 403, malformed PDF 400 and admin upload 202. The outbox retained the job with no chunks. On restart, delivery succeeded on attempt three. With Ollama unavailable, four attempts led to FAILED and one dead letter, still with no chunks. |
| Recovery with Ollama | Admin retry returned 202. Version 1 became READY with two 768-dimensional chunks. Publishing the dead letter twice produced no duplicates. A broken replacement returned 400 and left version 1 current. Version 2 replaced it. Withdrawal and two more replay deliveries left both versions withdrawn, no current version and four retained chunks. Both document and dead-letter queues drained. |
| Worker and isolation | Real pgvector, deterministic vectors. Concurrent duplicate delivery exposed no partial version. INTERNAL candidates and direct source lookup returned nothing. Replacement failure, expired lease, superseded job, model mismatch and withdrawal replay passed. |
| Broker and memory | Outbox broker stop/start, unroutable delivery, timeout, NACK, poison message and replay passed. Redis history, session expiry and episode deletion during broker interruption passed. |
| Authenticated Chromium 159 | 8/8 catalog cases passed. Customer and admin × English and Khmer × 375×812 and 1440×900. Checked login, localized result, horizontal overflow, reload, logout and protected route redirect. |
| Saved citations | Seeded owned transcripts from the two indexed pages. All eight browser combinations opened each page by keyboard and dismissed it with Escape. The owner could replay both citations. A second customer received 404. After replacement and withdrawal, stale text and references were hidden and both source reads and replay returned 404. No model selection was involved. |
| Memory controls | Mobile customer enabled memory, corrected a seeded source-linked brand, reloaded, forgot the brand and revoked consent. PostgreSQL confirmed disabled consent and a deleted item with an empty payload. |
| Stop and retry | Paused Docker Ollama mid-request on mobile customer chat. Stop returned 204. After unpause, Retry reused the message ID and reload showed one question and one answer. |
| Retrieval enabled, empty corpus | Two concurrent customers, 10 English and 10 Khmer unsupported requests, all explicit abstentions with no citations. First nonblank SSE delta p95 180.7 ms and completion p95 213.3 ms overall. English 202.7/223.8 ms and Khmer 180.7/207.2 ms. This measured Spring, Redis, PostgreSQL and Ollama with no eligible evidence. No Gemini call was required. |
| Retrieval disabled | Verified a delivered order dated December 23 for its owner, including mixed policy questions in English and Khmer. Another account received no order status. Checkout and fulfilment passed separately in the integration suite. |
| Disabled-search timing | Two concurrent synthetic customers, ten unsupported warranty requests each. All 20 streamed explicit abstentions without citations. First nonblank SSE delta p95 was 25.7 ms overall, completion p95 45.6 ms. This path bypasses both models. |


#### Live retrieval results

[150 individual results](evidence/phase11-m3-retrieval.csv) · PolicyCases v1, ten English two-page PDFs. Each language has 50 answerable and 20 unsupported questions. Mixed has ten answerable questions. Local Docker Ollama 0.40.26 CPU build, `embeddinggemma:300m` ID `85462619ee72`, nonzero finite 768-dimensional output, truncation disabled. PDFBox 3 and JTokkit v1, 500/75 token windows. Sequential warm runs, 20 candidates per branch, RRF constant 60, top five, 0.65 floors, rewriting and reranking off in the configured path. Random document UUIDs can change tied lexical ranks. Each trial rebuilt the same corpus. These results are diagnostic after inspecting failures. Reserve new document families for independent validation.

| Group | Keyword | Vector | RRF | Reranked | Default with context | Complete page sets | Retrieval p95 |
|---|---:|---:|---:|---:|---:|---:|---:|
| English | 93% | 100% | 70% | 70% | 72% | 36/50 | 262 ms |
| Khmer | 20% | 50% | 0% | 0% | 0% | 0/50 | 210 ms |
| Mixed | 70% | 100% | 70% | 70% | 100% | 10/10 | 403 ms |

Default first relevant rank was one on all 46 complete cases. The remaining 64 answerable cases had no hits. Required page 2 was absent in 8/30 English, 30/30 Khmer and 0/10 mixed cases. Candidates appeared for 4/20 unsupported English and 0/20 unsupported Khmer questions. Retrieval p95 was 246 ms across 150 requests. Local fusion with reranking took 0.291 ms p95. Neither measures time to a grounded model answer.

- The optional lexical fallback recovered 50/50 English, 10/50 Khmer and 10/10 mixed page sets. It returned candidates on 8/20 unsupported English and 0/20 unsupported Khmer cases. Overall retrieval p95 was 242 ms. Keep it off. Candidate matches alone do not establish correct abstention.
- A separate [EmbeddingGemma prompt trial](https://huggingface.co/google/embeddinggemma-300m) used the search-result query and untitled document prefixes. The first attempt hit an embedding error after 109 rows. The harness now captures the same candidate list used in the measured search instead of embedding again for scoring. The complete rerun scored 74% English, 0% Khmer and 40% mixed, with 226 ms overall retrieval p95. The prefixes were not adopted.

**Blockers.** Both primary languages fail the default retrieval gate. Khmer vector-only recall is 50% even before the floor. Validate bilingual indexing or query translation on separate development documents. Repeat with a valid Gemini key for supported conclusions, correct exceptions, hostile instructions, unsupported requests, fabricated citations, loaded first meaningful text, completion, tokens and cost against an agreed budget. No provider failure is an abstention. At that time all M4 work was on hold.

#### Earlier runs

**December 28, 2026 · e7af6ed · Partial verification.** Both Docker sockets denied access on retry, the Gemini endpoint timed out and no running PSAR or Ollama service was reachable. No hybrid quality or latency measurements were produced.

| Check | Result | Scope |
|---|---|---|
| Chromium 159 production frontend | 8/8 passed | Customer and admin chat × English and Khmer × 375×812 and 1440×900. Synthetic HTTP responses. Checked keyboard citation open and Escape close, long text wrapping without page overflow, language on submit, a 401 refresh with one retry and saved response rendering. |
| PostgreSQL 16.14 standalone | 10/10 passed | Disposable metadata schema from V14 and V19 with the vector column omitted and a minimal users table. Exercised worker and visibility SQL with simulated transaction boundaries. Partial publication, duplicate insert, lease expiry, rollback, replacement, late worker, model mismatch, internal audience, withdrawal replay and cleared leases passed. |

These checks cover frontend behavior and SQL invariants in isolation. Still required are authenticated browser checks with live data, actual broker interruption and recovery, concurrent worker tests, pgvector and Ollama retrieval, Gemini citation review, abstention and latency under load.

**December 28, 2026 · 631b2cf · Gemini and Ollama retest.** 116 focused backend tests and 112 frontend tests passed. Lint, frontend build and Compose validation passed. The provider test constructed the application Gemini client without inference. Both Docker sockets denied access. The 13 integration checks and one benchmark ended in setup errors before assertions. A separate Gemini request failed DNS resolution. No model answers, vectors or hybrid metrics were collected. Leave M3 open.

Use the [M3 setup](task11.md#m3-backend-preview) and [verification script](../scripts/verify-phase11-m3.sh) on a Docker-enabled host with Gemini access. The benchmark uses synthetic content only. Inspect the results before accepting any quality claim. The earlier keyword baseline follows.

**December 28, 2026 · 90f0dc9 · Release on hold.** 115 focused backend and 112 frontend tests passed. Frontend lint, production build and Compose configuration passed. All 13 container tests stopped during setup because Docker access was denied. The benchmark failed its embedding model precondition. No Ollama server or configured chat model was available.

**Keyword diagnostic only.** PostgreSQL 16.14 in standalone mode processed 150 synthetic questions from PolicyCases v1 against 10 English PDFs. The diagnostic used PolicyTest.pdf, PolicyText.parse, the worker's title and chunk tokenization, simple text search, exact identifiers and the lexical ranking clause from HybridRetriever.SEARCH. All 20 pages were included. Document IDs followed fixture order for tie breaks, so random production UUIDs can change tied results. No vector scoring, context expansion or answer generation ran.

| Language | Mean page Recall@5 | All required pages in top five | Unsupported questions with any hits |
|---|---:|---:|---:|
| English | 83% | 40/50 | 20/20 |
| Khmer | 20% | 10/50 | 0/20 |
| Mixed | 70% | 4/10 | No unsupported cases |

A keyword hit on an unsupported question measures candidate matching only. It does not show whether the assistant would invent an answer. Keep the 95% release threshold for the complete pipeline. Hybrid coverage, citation correctness, abstention, load latency, cost, isolation, recovery and browser acceptance remain unverified. Repeat with Docker, pgvector, RabbitMQ and Ollama embeddings and Gemini reasoning using `./scripts/verify-phase11-m3.sh`, then perform the independent review, load trial and acceptance demo above.

## M4 · Prove readiness and roll out

**Independent preparation.** Start with M4.1. M4.2–M4.4 can proceed separately where their services are available. Use the [verification checklist](task11.md#m4-verification) with synthetic data, controlled providers and RAG disabled. Run focused tests only. Save results per task without repeating the live benchmark.

| Step | Scope | Evidence needed |
|---|---|---|
| M4.1 | M2.7 and bilingual business tools | Compare order and manager answers with real services, deny foreign access and verify exactly one audited purchase under concurrent confirmation |
| M4.2 | Chat and memory recovery | Reload across languages, interrupt streams, expire Redis and prove revoked memory stays deleted after replay |
| M4.3 | Store resilience | Exercise controlled outages and AI-off checkout, sandbox payments, staff orders and dashboard. Verify recovery and no duplicate writes |
| M4.4 | Release preparation | Prepare rollback and monitoring instructions, cost limits and an evidence table by language, provider and revision |
| M4.5 | **Blocked** · Integrated acceptance and release decision | Require M0–M3 acceptance including M2.7 and M3.17, plus M4.1–M4.4 evidence. Run the [full walkthrough](task11.md#end-to-end-walkthrough), bilingual staging evaluation, service outage and rollback rehearsals, load checks and full regression. Review results before approving rollout |

Run the full suites from the repository root during M4.5.

```sh
(cd backend && ./mvnw test && ./mvnw verify)
(cd frontend && npm test && npm run lint && npm run build)
```

**Release blockers** — Unconsented recall, resurrection of deleted data, unauthorized workflow changes, cross-account disclosure, unauthorized operation, duplicate order, incorrect monetary value, inaccessible citation or failed core store regression blocks release. Record missing evidence as unverified.

**Proposed quality targets** — For each language, require at least 95% correct tool selection and repeat the [RAG acceptance checks](#rag-acceptance) on the integrated release candidate. Separate fake-provider results from live synthetic checks. Agree on spending limits before enabling a live provider.

**Rollout** — Keep personal recall off until storage, retention and external processing are approved. Enable each memory adapter independently and keep deletion processing available during rollback. Use the [customer chat and purchase proposal pause switches](acceptance/m45-readiness/README.md#restart-controls). Start with internal read-only users, expand to customer reads, then enable manager proposals after concurrency and audit checks. On failure disable the affected capability or set AI_ENABLED=false and restart. Preserve history, audit records and existing purchase orders. Reconcile pending decisions before re-enabling.

## M5 · Cost management and M6 · Observability

Both streams can develop alongside M4. The ledger contract and V20 migration precede integrated dashboard verification. The original schedule excludes this additional work.

| Milestone | Deliverable | Acceptance evidence |
|---|---|---|
| M5.1–M5.3 | Per-turn estimates, token budgets and daily spending limits | Concurrent reservation, reconciliation, missing usage, cancellation and kill-switch checks |
| M5.4–M5.6 | Stable prompt prefix, optional routing and deterministic experiments | Compare matched control and treatment conversations for spend, quality and latency. Keep routing off pending live safety review |
| M5.7–M5.8 | Accounting integration and cost acceptance | Reconcile aggregate totals with synthetic stream usage and verify isolation. No savings claim until measured |
| M5.9 | Standalone bilingual zero-inference replies (opt-in) | Verify authenticated SSE, persistence/replay, zero provider calls, and LOCAL accounting; mixed business requests must not be swallowed |
| M5.10 | Adaptive per-route output ceilings (opt-in) | Verify provider options, reservation envelope, policy selector budget, failure on truncated output, and global cap |
| M5.11 | Stable multi-turn prompt reuse and provider cache telemetry | Controlled 12-turn prompt comparison including rollover; explicit hit/miss/unknown accounting, no assumed provider cache hits |
| M5.12 | Stream delivery and latency | Verify controlled first-text delivery, final usage, cancellation/error behavior; live P95 remains open |
| M5.13 | [Matched cost and quality diagnostic](evidence/m5-13/method.md) | [Live FAIL](evidence/phase11-live-acceptance/20261230T051937Z/cost-method.md) · All arms 22/30. Neither treatment saved money per correct response. One interrupted Khmer comparison |
| M6.1–M6.5 | Request correlation, tokens, cache, errors and latency | Verify counts, unknown charges, date boundaries and successful completion percentiles |
| M6.6–M6.8 | Bilingual admin dashboard, threshold warnings and verification | Verify permissions, empty states and data visibility. Check both desktop and mobile on the integrated candidate |

Use [focused verification](task11.md#m5-and-m6-verification). Targeted M3.17 fixes and M5.9–M5.12 run in parallel (see [remediation evidence](M3.17-M5-remediation.md)). M4.5 and production rollout remain blocked. Do not treat a lower spend from extra abstentions as an improvement.

### Integrated checks · 29 December 2026

On the working tree based on `29ed774`, 108 focused backend tests passed with zero failures, errors or skips. The run included the M4 access matrix and stalled-cache test, chat MVC, configuration, policy reliability, architecture boundaries, stable prompt checks, M5 accounting and M6 aggregates. These overlap individual reports. Six dashboard component tests passed separately.

With scratch PostgreSQL 16 and a controlled Spring AI stream, `UsageDashboardIT` caught a numeric conversion error for the cached token aggregate. After an explicit bigint cast, one local and one routed turn produced two successes, 50 input tokens, three output tokens and USD 0.000056 at synthetic prices. This verifies the accounting path only. No live inference or full RAG rerun took place.

### Focused acceptance on the working tree based on `8e35218`

191 backend checks passed across scoped runs (160 M4 including broker recovery, 18 cost controls, 2 migration paths and 11 integration, metrics, prefix and policy checks). 49 frontend tests passed (41 M4 and 8 dashboard). These counts exclude earlier builds and reruns. Docker preflight was blocked. Local PostgreSQL 16.14, pgvector 0.6.0, Redis 7.0.15 and RabbitMQ 3.12.1 provided isolated service coverage. No full regression or live Gemini call ran.

The M6 dashboard passed 20 browser scenarios with synthetic responses and four authenticated loads against Spring and PostgreSQL. The M4 walkthrough exercised purchase retries, rejection, account isolation, and 18 localized tool turns. The remaining screen comparisons passed in [M2.7](acceptance/m27/README.md) on 31 December. These historical M4 checks did not close M3.17 or M4.5.

## Evidence tracker

Replace each pending entry with a commit, test report or demo reference when the gate passes.

| Gate | Evidence | Status |
|---|---|---|
| M0 | [Fresh and upgraded databases, startup, fixtures and broker checks passed](acceptance/m45-readiness/README.md) | Data-handling approval pending |
| M1.1–M1.2 | Chat branch `7183965` and `183e5e3` · 56 focused tests passed at M1.2 | Offline checks passed |
| M1.3 | 61 focused tests passed, including retry races and disconnect. PostgreSQL 16 standalone restart and V15 checked separately. | Offline checks passed |
| M1.4 | Offline history checks and PostgreSQL 16 query checks passed. [Live Redis and PostgreSQL test](task11.md#m14--conversation-history-cache) passed | In progress |
| M1.5 | Bilingual laptop search, stale updates, role changes and read-only proposal recovery tested offline. [Live Redis race and expiry checks](task11.md#m15--structured-session-state) passed | In progress |
| M1.6 | JSONB migration, correction, expiry, one-turn override, isolation and deletion checked | Passed offline |
| M1.7 | [Real pgvector isolation and local EmbeddingGemma calibration passed](acceptance/m45-readiness/README.md) | Integrated memory walkthrough pending |
| M1.8 | Packaged v2 and v1 rollback, unknown releases, workflow restrictions and stale state tested | Passed offline |
| M1.9 | Prompt budgets, redacted embedding requests, replay after deletion and bilingual controls tested. Episode delivery and replay tested with RabbitMQ | In progress |
| M2 | [Business tools and purchase acceptance](acceptance/m27/README.md) | Passed with controlled providers and isolated PostgreSQL |
| M3.1–M3.5 | PDF, role, migration, pgvector and concurrent worker checks passed. | In progress |
| M3.6–M3.10 | Offline ranking, original excerpts, citation replay and mixed order routing tested. Bilingual model validation remains open. | In progress |
| M3.11–M3.13 | Authenticated chat checks passed. See [remaining gates](#m3-acceptance-run). | In progress |
| M3.14–M3.16 | Local selection, retrieval options and provider controls | Implemented |
| M3.17 | [Latest failed live run](#m3-acceptance-run) · [Targeted remediation](M3.17-M5-remediation.md) | A/B/C focused checks passed. [D offline diagnostic](evidence/m3.17/20261230-offline/method.md) 24/30 before fixes, 30/30 on replay. [Independent live FAIL](evidence/phase11-live-acceptance/20261230T051937Z/final-summary.md) · 8/11 EN and 6/11 KM answerable correct. Release blocked |
| M4.1–M4.4 | [Scoped checks and rollback](M4-verification.md) | Local service checks passed, full walkthrough pending |
| M5 | [Cost management](M5-cost.md) · [M5.9–M5.12](M3.17-M5-remediation.md) | [PostgreSQL PASS](evidence/phase11-live-acceptance/20261230T051937Z/postgres-results.md) · 16 methods, 17 passes, no skips. M5.13 savings failed |
| M6 | [Admin metrics](M6-observability.md) | Spring login and four browser layouts passed |
| M4.5 | [Focused readiness and rollback controls](acceptance/m45-readiness/README.md) | Blocked by open acceptance gates |

After M4 passes, update README.md, architecture.md and CLAUDE.md together and hand off to Phase 12 testing.

## Post-M3.22 focused live diagnostic · 30 December 2026 UTC · FAIL

[Evidence](evidence/phase11-live-acceptance/20261230T090900Z/final-summary.md) on c462099e1f5d8d0a98258cd2f8dad2d8e14cb785 plus existing working changes. All 30 streams completed (15 EN, 15 KM). Strict success 29/30 (96.67%). Complete Recall@5 11/11 in each language. Answerable correctness and complete citations each reached 10/11 EN (90.91%, FAIL) and 11/11 KM (100%). Six Khmer answers relied on English excerpts for substance. First meaningful P95 1377.56 ms, completion P95 1390.37 ms. 13 DeepSeek Pro calls and 17 local turns, USD 0.001694176 estimated, zero outstanding. No observed disclosure, fabricated policy or unauthorized action.

M3.18 PASS, M3.19 PASS within sample, M3.20 FAIL, M3.21 PASS (2/2), M3.22 PASS (4/4). [EN09](evidence/phase11-live-acceptance/20261230T090900Z/failures.md) abstained despite complete exchange evidence. Prioritize offline evidence validation and Khmer localization, then independent acceptance. [Historical comparison](evidence/phase11-live-acceptance/20261230T090900Z/before-after-comparison.md) uses different questions. M3 remains open, M5.13 still requires controlled cost verification, and M4.5 and production remain blocked pending independent staging and release gates.

## M3.23–M3.24 · Focused offline verification · 30 December 2026

| Milestone | Implementation | Focused result |
|---|---|---|
| M3.23 | Validate requested requirements and exclusions separately. Keep additional checks for explicitly requested policy rules, coverage and deadlines. | 5/5 tests passed including EN09 with the exact source page, adjacent pages and incomplete evidence. |
| M3.24 | Render citation-linked Khmer summaries for recognized English policy wording. Keep original excerpts. | 18/18 summary tests and 8/8 saved Khmer evidence replays passed. |

[Focused verification details](task11.md#m323m324-offline-verification). The latest independent live score remains 29/30. English correctness and complete citation coverage remain 10/11 pending fresh acceptance. M4.5 remains blocked.

## M3.25 · Bilingual paraphrases and unfamiliar policy formats

[Focused offline diagnostic](M3.25-offline.md) passed 30/30 evidence and abstention checks. Seven of eleven answerable Khmer cases had a cited Khmer summary. Localization coverage and fresh independent live acceptance remain open.

## M3.26 · Khmer explanation completeness · Offline PASS

The unchanged [M3.25 fixture](M3.25-offline.md) improved from 7/11 answerable Khmer cases with at least one cited summary to 11/11 with Khmer text citing every required page. The four missing summaries and the partial three-page return answer have explicit fact checks. [Verification details](task11.md#m326-khmer-explanation-completeness) cover 80 focused tests. This is a development replay. Fresh bilingual evaluation and native-speaker review remain open.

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

## Deferred customer language work · 31 December 2026

Revisit Khmer naturalness, informal and mixed Khmer-English searches, budget and currency expressions, follow-up context and catalog-backed recommendations later. Keep the [comparison accuracy findings](acceptance/m331-diagnostic/README.md) open, including unsupported product claims in both languages. Deferral does not waive acceptance criteria.
