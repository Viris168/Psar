# Phase 11 · Independent M4 verification

29 December 2026 · Working tree based on `8e35218` · `task11/agent-a-chat` · Synthetic fixtures only

**31 December update** — [M4.1 and M2.7 passed controlled verification](acceptance/m27/README.md) on `c462099` plus local changes. [M4.2–M4.3 readiness checks and pause switches](acceptance/m45-readiness/README.md) now have Docker and controlled provider evidence. M4.4 preparation is complete. M4.5 stays blocked. The following historical results are separate from the [new test report](acceptance/m27/results.md).

## Focused results

| Scope | Result | What this demonstrates |
|---|---|---|
| M4.1 | 8 parameterized tests passed | Eight business intents × two languages × four roles. Each parser output maps to the expected capability and authorization decision. |
| M4.1–M4.3 | 65 backend checks passed | 44 MVC checks, nine memory, one offline history, three admission, four provider guard, two bounded tool and two sales checks. Includes controller-level double confirmation, rejection races, rollback, role removal, interrupted streams, cross-language continuity, revocation and delayed delivery. |
| M4.2 | 1 cache fault test passed | A loopback server stalls and closes connections. Jedis reads fall back to the history loader and session replacement reports failure. |
| M4.3 | 3 configuration and 32 store unit checks passed | AI-off binding without a key, pricing, order states, simulated payments and webhook parsing. |
| M4.1–M4.3 | 41 frontend tests passed in seven files | Chat, purchase approvals, admin order list and detail, checkout, payment panel and dashboard components. |
| M4.1 | 3 PostgreSQL service tests passed | Catalog visibility, M2 sales and membership comparisons, foreign order denial and two independent transactions racing to approve one purchase. |
| M4.2 | 2 Redis and PostgreSQL tests passed | One winning session write, rejection of stale updates after expiry, role and owner isolation, eviction, malformed cache data, history fallback during a 2.5 second Redis pause and rehydration. |
| M4.3 | 45 AI-off integration tests passed | One checkout flow, 6 simulated payment, 7 webhook, 14 admin order, 15 sales report and 2 low-stock checks through Spring and MockMvc. |
| Testcontainers | Blocked at Docker preflight, exit 2 | Desktop and default sockets denied access. The local runs below used separate disposable services. |

**Initial subtotal** — 159 focused backend tests (109 offline, 48 store integration, 2 Redis integration) and 41 frontend tests passed with zero failures or skips. These totals exclude an earlier rehearsal without the vector extension. No live model inference or real payment service was used.

**Concurrent purchase result.** Two synchronized service calls for one proposal returned the same confirmed decision. Five units at USD 2.50 produced one PENDING order totaling USD 12.50 and one execution audit. Stock stayed at 17 and the stock movement count did not change. A rejected proposal stayed rejected and a manager demoted to staff could no longer approve a waiting proposal.

**Scope.** Both local integration groups used PostgreSQL 16.14 with pgvector and all 20 original Flyway migrations. Redis 7.0.15 ran on loopback. A temporary backend copy disabled the Testcontainers database bean and substituted local service connections and the Jedis client pause command for Docker setup. Production code, migration files and test assertions stayed intact. The offline MVC tests use H2 and simulated business dependencies. The local PostgreSQL tests exercise real Spring services with synthetic accounts, a fake payment gateway and in-memory file storage. Browser and broker evidence follows.

## Additional checks with local services

A separate PostgreSQL and RabbitMQ 3.12.1 run passed EpisodeDeliveryTest. A disposable copy replaced container startup and broker lifecycle commands with loopback services and local rabbitmqctl stop_app and start_app. The broker outage left the job pending. Revoking consent before recovery and replay left zero episodes for the deleted user. Duplicate delivery, model change and owner isolation checks passed. Vector responses were controlled. This adds one backend pass to the subtotal above for 160 M4 checks. The subsequent 31 December run verified RabbitMQ 4 in Docker on `c462099` plus local changes.

Chromium used Spring login with synthetic accounts, RAG off and the paid provider disabled. Five customer prompts, two manager prompts and two admin prompts completed in each of the English and Khmer interfaces. The fixture had one $5 rice product, 17 units against a threshold of 20, zero points and no orders or active membership. Responses followed the interface locale. Staff received HTTP 403 for sales and proposal creation. The earlier service tests cover cross-account orders. The later M2.7 run compared nonempty API and chat data in rendered React components.

Two independently authenticated manager pages submitted the same proposal at USD 2.50 for five units. The draft survived reload and was absent from the other administrator's queue. Both submissions returned the same order number. PostgreSQL showed one pending order for USD 12.50, one execution audit and unchanged inventory. A second proposal was rejected. A third was confirmed with its HTTP response deliberately dropped. Reload showed no outstanding draft and the database had exactly two orders across all three proposals. The controlled stream and persisted chat contained no unit cost.

## Reproduction

Use installed frontend dependencies and a populated Maven cache. Run from the repository root, one command at a time. Integration mode requires accessible Docker and isolated Testcontainers. Exit 2 means Docker is unavailable.

```sh
scripts/verify-phase11-m4.sh offline
scripts/verify-phase11-m4.sh integration
```

When Docker is unavailable, put local PostgreSQL 16 binaries with pgvector and Redis 7 on PATH and run the focused alternatives below. They require Linux, Python 3, OpenSSL and a populated Maven cache. Each command starts its own scratch database and removes it on exit. Run as an unprivileged user.

```sh
scripts/verify-phase11-m4-postgres.sh store
scripts/verify-phase11-m4-postgres.sh redis
```

The script clears the Gemini key for its child processes and defaults AI and retrieval off. Fixtures can explicitly enable local test doubles. Do not supply real account or payment data. The integration group covers catalog, M2 delivery, history, Redis sessions, episode replay, checkout, simulated payment, webhook, staff orders, low stock and sales report checks.

## Remaining live checks and rollback rehearsal

Run these in an isolated deployment with controlled providers and `AI_RAG_ENABLED=false`. Capture the starting revision, configuration flags and service states. Never copy credentials into evidence.

1. **Completed under controlled conditions.** For the later integrated rehearsal, repeat the [M2.7 demo](Phase-11-M2-Plan.md#m27-acceptance-demo). Compare English and Khmer tool results with source screens, check foreign order denial and staff restrictions. Race two manager tabs on a fresh proposal for five units at USD 2.50. Verify one PENDING order totaling USD 12.50, one AI_ACTION, unchanged inventory and no transcript costs. Repeat with rejection and role removal. Stop on any unauthorized action.
2. Follow [walkthrough step 6](task11.md#end-to-end-walkthrough). Interrupt one stream and retry the same client ID. Expire the synthetic session key and verify only authorized history is restored. Check account B lacks account A's context. Correct a preference during broker loss. Revoke consent and replay the delayed synthetic job after broker recovery. Verify the deleted item remains absent and no duplicate episode appears.
3. Interrupt each isolated dependency separately, restore it and check health before the next fault. Watch stream failures, timeouts, outstanding outbox jobs, duplicate decisions and dead letters. Verify the UI distinguishes failure from missing evidence. Capture before and after order, audit and inventory counts.
4. Set `AI_ENABLED=false`, restart the isolated backend and verify checkout, simulated payment, staff order updates and dashboard totals. On a fault, keep AI off, preserve history, audit and database volumes, and reconcile pending approvals against committed orders before any retry. Keep deletion processing available. Restore the prior compatible application revision and flags only after the store passes the smoke checks. Recheck account isolation and replay safety before re-enabling affected capabilities.

## Evidence template

Record one row per controlled or live run. The live model budget for independent M4 work is USD 0. Keep raw prompts and customer identifiers out of reports. A missing measurement is unknown.

| Revision and changes | Mode and flags | Language | Check | Samples | Passed / failed / skipped | First text P95 | Model calls and estimated USD | Recovery evidence | Remaining gap |
|---|---|---|---|---:|---|---|---|---|---|
| Pending | Isolated services, RAG off | EN / KM separately | Integrated outage rehearsal | — | Unverified | — | — | — | Docker and browser rerun |
