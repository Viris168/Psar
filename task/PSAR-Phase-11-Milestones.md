# PSAR Phase 11 · AI shopping assistant milestones

[Architecture](../phase-11-architecture.md) · [Original diagrams before memory expansion](../PSAR-Architecture.pdf) · [Engineering tasks and API contracts](task11.md)

**Release outcome** — A customer can track an order in Khmer, continue in English after a reload and verify a policy citation. A manager can review low stock and turn a proposal into exactly one purchase order. Customers can opt into cross-chat recall, review saved items and forget them. The store works with AI disabled.

**Current position** — M1.1–M1.3 passed offline checks on `task11/agent-a-chat`. M1.4–M1.9 have an [implementation](task11.md#memory-implementation-contracts) for laptop searches and explicit brand preferences. 83 focused backend tests and 98 frontend tests passed. Live Redis, RabbitMQ, pgvector, embedding calibration and production policy approval remain open. See [handoff](task11.md#step-0-handoff).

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
| M3 · Document search, chat and memory controls | C | 4–12 | 31–39 | Both interfaces show citations and memory controls |
| M4 · Integration and release | Lead + A/B/C | 21–25 | 40–44 | Recovery, evaluation and store regressions pass |

M1–M3 start from the same verified M0 commit. Use fakes for missing dependencies. Integrate A, then B, then C. Start M4 after all three pass their individual checks. A failed gate moves dependent dates.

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
- [ ] Complete M2.1–M2.4 from the [delivery plan](Phase-11-M2-Plan.md#m2-sequence). Verify real catalog visibility, promotion routing, owned orders, loyalty, subscriptions, inventory and reporting. Recheck role and ownership at execution.
- [ ] Reconcile the Task 10 fixture against USD 12.50 for January and USD 20.50 for January 31 through February 1 in Phnom Penh.
- [ ] Save an immutable proposal. Collect unit costs only in the private review form. Lock and revalidate on confirmation, then commit the order, decision and execution audit together.
- [ ] Test rejection, expiry, role removal, audit failure and competing decisions. Keep receiving, stock adjustments, refunds and payment changes outside chat.

**Demo** — Propose five units of product A. Confirm from two tabs. Verify exactly one PENDING purchase order, one AI_ACTION execution record and zero stock movements. Force audit failure on a fresh proposal and verify rollback.

## M3 · Publish policies and deliver both interfaces

- [ ] Build admin PDF upload, private storage, transactional outbox delivery, RabbitMQ indexing and replay-safe chunk writes. Publish complete versions atomically.
- [ ] Filter current READY documents by audience and embedding model before ranking. Validate citations against authorized passages and retain page numbers.
- [ ] Deliver storefront and admin chat with history, cancel, retry, citations and private proposal review. Check mobile and desktop layouts in Khmer and English.
- [ ] Add opt-in, inspect, correct, forget and revoke controls in both languages. Verify that the UI reflects deletion even while background cleanup is pending.

**Demo** — Upload the synthetic return policy during a broker outage. Restore the broker and verify the seven-day fixture answer cites page one in both languages. Show that a broken replacement leaves the previous version available. Test an unknown rule, a restricted PDF and a document containing misleading instructions.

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

**Proposed quality targets** — For each language, at least 95% correct tool selection and 95% policy answers supported by cited passages on answerable cases. Measure abstentions separately on unanswerable cases. Target p95 first visible response within three seconds under a documented staging load. Separate fake-provider results from live synthetic checks. Agree on spending limits before enabling a live provider.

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
| M2 | Explicit catalog commands tested with a mock. Database comparison, other tools, race tests and audit checks pending | Started |
| M3 | Citation checks, recovery log and UI walkthrough | Pending |
| M4 | Tested commit, suite results, evaluation report and rollback rehearsal | Pending |

After M4 passes, update README.md, architecture.md and CLAUDE.md together and hand off to Phase 12 testing.
