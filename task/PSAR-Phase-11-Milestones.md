# PSAR Phase 11 · AI shopping assistant milestones

[Architecture](../phase-11-architecture.md) · [Original diagrams before memory expansion](../PSAR-Architecture.pdf) · [Engineering tasks and API contracts](task11.md)

**Release outcome** — A customer can track an order in Khmer, continue in English after a reload and verify a policy citation. A manager can review low stock and turn a proposal into exactly one purchase order. Customers can opt into cross-chat recall, review saved items and forget them. The store works with AI disabled.

**Current position** — M1.1–M1.3 passed offline checks on `task11/agent-a-chat`. M1.4–M1.9 have an [implementation](task11.md#memory-implementation-contracts) for laptop searches and explicit brand preferences. M2.1–M2.6 are implemented on that branch. The M3 branch passed 116 focused backend tests and 112 frontend tests, lint and production build. M2.7 awaits live acceptance. Live Redis, RabbitMQ, pgvector, embedding calibration and production policy approval remain open. See [handoff](task11.md#step-0-handoff).

[M1 acceptance and M2 delivery plan](Phase-11-M2-Plan.md) covers the live checks, service contracts, estimates and demo. The revised M2 estimate is ten working days including the private review form and integration tests.

## Delivery calendar

Revised planning estimates in working days, counting from project start. These are estimates for the expanded scope, not committed dates. The parallel schedule assumes three independent workstreams and lead integration time. For one developer, follow the solo column. Reserve the final two days of M4 for fixes and retesting.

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

The parallel M3 window includes two days for C to support M2. The solo estimate is 55 working days for Phase 11. These day numbers describe the full project, not remaining effort. M1–M3 start from the same verified M0 commit. Use fakes for missing dependencies. Integrate A, then B, then C. Start M4 after all three pass their individual checks. A failed gate moves dependent dates.

## M0 · Freeze shared contracts

- [ ] Test a clean database and a V13 upgrade with pgvector. Verify 768 dimensions and startup with AI disabled.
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
- [ ] Run the [M2.7 acceptance demo](Phase-11-M2-Plan.md#m27-acceptance-demo), including real database comparisons and AI-disabled checkout and payment regressions.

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

| Day within M4 | Deliverable | Required evidence |
|---|---|---|
| 1 | Integrated build | Run the [full walkthrough](task11.md#end-to-end-walkthrough) with real services and controlled providers |
| 2 | Quality and cost report | Record tool accuracy, supported policy answers, first visible response p95, tokens and cost by language, model and sample size |
| 3 | Recovery rehearsal | Interrupt provider, broker, worker and Redis. Verify JSONB recall during broker downtime and replay a deleted episode job. Disable AI and verify checkout, payments, staff orders and dashboard |
| 4 | Fixes and regression | Rerun affected checks and full suites. Attach results to the tested commit |
| 5 | Release decision | Review evidence, document rollback and update phase status only on approval |

Run from the repository root.

```sh
(cd backend && ./mvnw test && ./mvnw verify)
(cd frontend && npm test && npm run lint && npm run build)
```

**Release blockers** — Unconsented recall, resurrection of deleted data, unauthorized workflow changes, cross-account disclosure, unauthorized operation, duplicate order, incorrect monetary value, inaccessible citation or failed core store regression blocks release. Record missing evidence as unverified.

**Proposed quality targets** — For each language, require at least 95% correct tool selection and repeat the [RAG acceptance checks](#rag-acceptance) on the integrated release candidate. Separate fake-provider results from live synthetic checks. Agree on spending limits before enabling a live provider.

**Rollout** — Keep personal recall off until storage, retention and external processing are approved. Enable each memory adapter independently and keep deletion processing available during rollback. Add separate controls for read-only chat and purchase proposals. Start with internal read-only users, expand to customer reads, then enable manager proposals after concurrency and audit checks. On failure disable the affected capability or set AI_ENABLED=false and restart. Preserve history, audit records and existing purchase orders. Reconcile pending decisions before re-enabling.

## Evidence tracker

Replace each pending entry with a commit, test report or demo reference when the gate passes.

| Gate | Evidence | Status |
|---|---|---|
| M0 | `3515c52` · 10 offline tests passed · 13 Docker checks blocked at setup | Verification and approval pending |
| M1.1–M1.2 | Chat branch `7183965` and `183e5e3` · 56 focused tests passed at M1.2 | Offline checks passed |
| M1.3 | 61 focused tests passed, including retry races and disconnect. PostgreSQL 16 standalone restart and V15 checked separately. | Offline checks passed |
| M1.4 | Offline history checks and PostgreSQL 16 query checks passed. [Live Redis and PostgreSQL test](task11.md#m14--conversation-history-cache) pending Docker access | In progress |
| M1.5 | Bilingual laptop search, stale updates, role changes and read-only proposal recovery tested offline. [Live Redis race and expiry checks](task11.md#m15--structured-session-state) pending Docker access | In progress |
| M1.6 | JSONB migration, correction, expiry, one-turn override, isolation and deletion checked | Passed offline |
| M1.7 | V18 lifecycle SQL checked on PostgreSQL 16 with a substitute vector column. Real ranking and model calibration remain open | In progress |
| M1.8 | Packaged v2 and v1 rollback, unknown releases, workflow restrictions and stale state tested | Passed offline |
| M1.9 | Prompt budgets, redacted embedding requests, replay after deletion and bilingual controls tested. Live broker rehearsal pending | In progress |
| M2 | December 27, 2026 · Local tests, lint and build passed. Three integration tests blocked at Docker startup | Live acceptance open |
| M3.1–M3.5 | PDF and access tests passed. PostgreSQL 16 rehearsal used scalar similarity. Docker blocked the pgvector and migration tests. | In progress |
| M3.6–M3.10 | Offline ranking, original excerpts, citation replay and mixed order routing tested. Bilingual model validation remains open. | In progress |
| M3.11–M3.13 | UI tests and synthetic evaluation harness available. Docker and Ollama trials, UI walkthrough, held-out results, load report and outage rehearsal remain open. | In progress |
| M4 | Tested commit, suite results, evaluation report and rollback rehearsal | Pending |

After M4 passes, update README.md, architecture.md and CLAUDE.md together and hand off to Phase 12 testing.
