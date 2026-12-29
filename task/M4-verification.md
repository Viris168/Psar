# Phase 11 · Independent M4 verification

29 December 2026 · Base `29ed774` · `task11/agent-a-chat` · Synthetic fixtures only

**M4.1–M4.3 have partial evidence. M4.4 preparation is complete.** No live inference, RAG benchmark, real checkout or provider charges were requested. M2.7 needs its real-service walkthrough. M3.17 stays deferred and M4.5 stays blocked.

## Focused results

| Scope | Result | What this demonstrates |
|---|---|---|
| M4.1 | 8 parameterized tests passed | Eight business intents × two languages × four roles. Each parser output maps to the expected capability and authorization decision. |
| M4.1–M4.3 | 65 backend checks passed | 44 MVC checks, nine memory, one offline history, three admission, four provider guard, two bounded tool and two sales checks. Includes controller-level double confirmation, rejection races, rollback, role removal, interrupted streams, cross-language continuity, revocation and delayed delivery. |
| M4.2 | 1 cache fault test passed | A loopback server stalls and closes connections. Jedis reads fall back to the history loader and session replacement reports failure. |
| M4.3 | 3 configuration and 32 store unit checks passed | AI-off binding without a key, pricing, order states, simulated payments and webhook parsing. |
| M4.1–M4.3 | 41 frontend tests passed in seven files | Chat, purchase approvals, admin order list and detail, checkout, payment panel and dashboard components. |
| Testcontainers | Blocked at Docker preflight | The Desktop and default daemon sockets both denied access. No real database, broker, Redis expiry, sandbox checkout or two-tab browser rerun in this pass. |

**Total** — 109 backend and 41 frontend checks passed, zero failures or skips in the completed groups. The 97 existing backend checks and frontend tests ran in the working tree. A concurrent M6 edit interrupted compilation of another group. The 12 additional checks ran in an isolated export of the base with the new M4 tests added. An initial loopback fixture left connections waiting indefinitely, so it now accepts and closes connections after a bounded delay. Repeat on the integrated revision before sign-off.

The MVC fixture uses H2 and simulated business dependencies. It overrides application flags for controlled tests and mocks policy retrieval and inference. Its explicit RAG-off case removes the policy adapter. The pricing and payment unit tests alone cannot verify the running store with AI disabled. Review [historical suite counts](evidence/m3.17/20261229T102037Z/regression.csv) and [prior outage evidence](evidence/m3.17/20261229T102037Z/recovery-report.md) separately.

## Reproduction

Use installed frontend dependencies and a populated Maven cache. Run from the repository root, one command at a time. Integration mode requires accessible Docker and isolated Testcontainers. Exit 2 means Docker is unavailable.

```sh
scripts/verify-phase11-m4.sh offline
scripts/verify-phase11-m4.sh integration
```

The script clears the Gemini key for its child processes and defaults AI and retrieval off. Fixtures can explicitly enable local test doubles. Do not supply real account or payment data. The integration group covers catalog, M2 delivery, history, Redis sessions, episode replay, checkout, simulated payment, webhook, staff orders, low stock and sales report checks.

## Remaining live checks and rollback rehearsal

Run these in an isolated deployment with controlled providers and `AI_RAG_ENABLED=false`. Capture the starting revision, configuration flags and service states. Never copy credentials into evidence.

1. Complete the [M2.7 demo](Phase-11-M2-Plan.md#m27-acceptance-demo). Compare English and Khmer tool results with source screens, check foreign order denial and staff restrictions. Race two manager tabs on a fresh proposal for five units at USD 2.50. Verify one PENDING order totaling USD 12.50, one AI_ACTION, unchanged inventory and no transcript costs. Repeat with rejection and role removal. Stop on any unauthorized action.
2. Follow [walkthrough step 6](task11.md#end-to-end-walkthrough). Interrupt one stream and retry the same client ID. Expire the synthetic session key and verify only authorized history is restored. Check account B lacks account A's context. Correct a preference during broker loss. Revoke consent and replay the delayed synthetic job after broker recovery. Verify the deleted item remains absent and no duplicate episode appears.
3. Interrupt each isolated dependency separately, restore it and check health before the next fault. Watch stream failures, timeouts, outstanding outbox jobs, duplicate decisions and dead letters. Verify the UI distinguishes failure from missing evidence. Capture before and after order, audit and inventory counts.
4. Set `AI_ENABLED=false`, restart the isolated backend and verify checkout, simulated payment, staff order updates and dashboard totals. On a fault, keep AI off, preserve history, audit and database volumes, and reconcile pending approvals against committed orders before any retry. Keep deletion processing available. Restore the prior compatible application revision and flags only after the store passes the smoke checks. Recheck account isolation and replay safety before re-enabling affected capabilities.

## Evidence template

Record one row per controlled or live run. The live model budget for independent M4 work is USD 0. Keep raw prompts and customer identifiers out of reports. A missing measurement is unknown.

| Revision and changes | Mode and flags | Language | Check | Samples | Passed / failed / skipped | First text P95 | Model calls and estimated USD | Recovery evidence | Remaining gap |
|---|---|---|---|---:|---|---|---|---|---|
| Pending | Isolated services, RAG off | EN / KM separately | M2.7 and outage demo | — | Unverified | — | — | — | Docker and browser rerun |
