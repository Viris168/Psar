# PSAR Phase 11 · AI shopping assistant milestones

[Architecture](../phase-11-architecture.md) · [Large diagrams](../PSAR-Architecture.pdf) · [Engineering tasks and API contracts](task11.md)

**Release outcome** — A customer can track an order in Khmer, continue in English after a reload and verify a policy citation. A manager can review low stock and turn a proposal into exactly one purchase order. The store works with AI disabled.

**Current position** — M0 contracts and offline fixtures are ready. Docker verification and production policy approval remain open. See [handoff](task11.md#step-0-handoff).

## Delivery calendar

Proposed estimates in working days. The parallel schedule assumes three independent workstreams and lead integration time. For one developer, follow the solo column. Reserve the final two days of M4 for fixes and retesting.

| Milestone | Owner | Parallel days | Solo days | Ready when |
|---|---|---|---|---|
| M0 · Shared foundation | Lead | 1–3 | 1–3 | All teams can run the same offline fixtures |
| M1 · Chat and memory | A | 4–7 | 4–7 | A bilingual conversation survives a reload |
| M2 · Business tools | B | 4–8 | 8–12 | Two confirmations create one order |
| M3 · Document search and UI | C | 4–10 | 13–19 | Both chat surfaces show verifiable citations |
| M4 · Integration and release | Lead + A/B/C | 11–15 | 20–24 | Recovery, evaluation and store regressions pass |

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

## M1 · Stream and restore private conversations

- [ ] Implement authenticated conversation creation, paged history, streaming POST and cancellation. Persist the reply before emitting done.
- [ ] Bound memory, concurrent streams, request frequency, token use and tool rounds. Enforce the configured deadline across the whole turn.
- [ ] Handle duplicate requests, disconnected clients and stale turns. Exclude partial replies and restricted content after role changes.

**Demo** — Split Khmer characters across network reads. Interrupt the stream, reload, retry the same message ID and continue in English. Show one final reply, ordered history and no data visible to another account.

## M2 · Connect live tools and purchase decisions

- [ ] Connect catalog, promotions, owned orders, loyalty, subscriptions, inventory and dashboard reporting through existing services. Recheck role and ownership at execution.
- [ ] Reconcile the Task 10 fixture against USD 12.50 for January and USD 20.50 for January 31 through February 1 in Phnom Penh.
- [ ] Save an immutable proposal. Collect unit costs only in the private review form. Lock and revalidate on confirmation, then commit the order, decision and execution audit together.
- [ ] Test rejection, expiry, role removal, audit failure and competing decisions. Keep receiving, stock adjustments, refunds and payment changes outside chat.

**Demo** — Propose five units of product A. Confirm from two tabs. Verify exactly one PENDING purchase order, one AI_ACTION execution record and zero stock movements. Force audit failure on a fresh proposal and verify rollback.

## M3 · Publish policies and deliver both interfaces

- [ ] Build admin PDF upload, private storage, transactional outbox delivery, RabbitMQ indexing and replay-safe chunk writes. Publish complete versions atomically.
- [ ] Filter current READY documents by audience and embedding model before ranking. Validate citations against authorized passages and retain page numbers.
- [ ] Deliver storefront and admin chat with history, cancel, retry, citations and private proposal review. Check mobile and desktop layouts in Khmer and English.

**Demo** — Upload the synthetic return policy during a broker outage. Restore the broker and verify the seven-day fixture answer cites page one in both languages. Show that a broken replacement leaves the previous version available. Test an unknown rule, a restricted PDF and a document containing misleading instructions.

## M4 · Prove readiness and roll out

| Day within M4 | Deliverable | Required evidence |
|---|---|---|
| 1 | Integrated build | Run the [full walkthrough](task11.md#end-to-end-walkthrough) with real services and controlled providers |
| 2 | Quality and cost report | Record tool accuracy, supported policy answers, first visible response p95, tokens and cost by language, model and sample size |
| 3 | Recovery rehearsal | Interrupt provider, broker and worker. Disable AI and verify checkout, payments, staff orders and dashboard |
| 4 | Fixes and regression | Rerun affected checks and full suites. Attach results to the tested commit |
| 5 | Release decision | Review evidence, document rollback and update phase status only on approval |

Run from the repository root.

```sh
(cd backend && ./mvnw test && ./mvnw verify)
(cd frontend && npm test && npm run lint && npm run build)
```

**Release blockers** — Any cross-account disclosure, unauthorized operation, duplicate order, incorrect monetary value, inaccessible citation or failed core store regression blocks release. Record missing evidence as unverified.

**Proposed quality targets** — For each language, at least 95% correct tool selection and 95% policy answers supported by cited passages on answerable cases. Measure abstentions separately on unanswerable cases. Target p95 first visible response within three seconds under a documented staging load. Separate fake-provider results from live synthetic checks. Agree on spending limits before enabling a live provider.

**Rollout** — Add separate controls for read-only chat and purchase proposals. Start with internal read-only users, expand to customer reads, then enable manager proposals after concurrency and audit checks. On failure disable the affected capability or set AI_ENABLED=false and restart. Preserve history, audit records and existing purchase orders. Reconcile pending decisions before re-enabling.

## Evidence tracker

Replace each pending entry with a commit, test report or demo reference when the gate passes.

| Gate | Evidence | Status |
|---|---|---|
| M0 | `3515c52` · 10 offline tests passed · 13 Docker checks blocked at setup | Verification and approval pending |
| M1 | Bilingual stream, retry and isolation tests | Pending |
| M2 | Service comparisons, race tests and audit counts | Pending |
| M3 | Citation checks, recovery log and UI walkthrough | Pending |
| M4 | Tested commit, suite results, evaluation report and rollback rehearsal | Pending |

After M4 passes, update README.md, architecture.md and CLAUDE.md together and hand off to Phase 12 testing.
