# PSAR Phase 12 — Testing and release readiness

Proposed 2 January 2027. [T12.1 baseline audit](T12.1-audit.md) completed on clean main with 23 focused tests passing. [Phase 11 offline remediation](Phase-11-offline-remediation.md) passed 21 focused tests on the experimental working tree. Phase 11 acceptance and rollout remain open.

[T12.2 focused verification](T12.2-offline.md) passed 74 tests, including the T12.1 baseline. Five promotion checks now fail on a missing discount. The [structured policy replay](Phase-11-offline-remediation.md) passed 37 targeted checks across 21 practice questions.

[T12.3 focused verification](T12.3-offline.md) passed 101 distinct checks, including a new confirmed-message restart test. All eight integration classes outside normal discovery are classified. The [experimental decoder](Phase-11-offline-remediation.md) passed both historical replay groups (37 and 38 turns). Live acceptance remains open.

Next, prepare T12.4 English and Khmer browser fixtures and check independent policy paraphrases offline.

## First decision

Use a clean revision of main for the store baseline. Record its commit and keep the pending experiment/policy-writer edits separate. Run the same checks on the eventual integrated candidate and flag differences. Never discard local edits to obtain a clean baseline.

The local practice report at `bilingual/ai-practice/structured/summary.csv` compares three rotations of 102 questions. The structured variant reduced mean duration from 3.172 s to 1.420 s but increased wrong answers from 18 to 44 and wrong refusals from 18 to 31 across 306 attempts. Keep it experimental. These repeated questions measure regression behavior. Reserve unseen questions for acceptance.

## Phase 11 work that still controls release

- [ ] Reconcile the [Phase 11 checklist](task11.md#done-when) with evidence for M0, memory consent and deletion, M3 grounding, M5.13 cost and multi-turn latency, and M4.1–M4.4. Record each remaining blocker and the revision tested.
- [ ] Replay saved English and Khmer failures offline. Separate retrieval misses, unsupported claims, incorrect calculations, citation errors and unnecessary refusals. Include keyboard prices, lamp placement and umbrella advice from [M3.31](acceptance/m331-diagnostic/README.md). Add a paraphrase and a missing-evidence case for each fix.
- [ ] Before paid evaluation, reconcile spending and outstanding holds and confirm the authorized scope. Use the existing [acceptance gates](PSAR-Phase-11-Milestones.md). Report each language separately, including first meaningful text, completion time and cost per correct task.
- [ ] Keep M4.5 blocked until its prerequisites pass. Share evidence with Phase 12 when revision, configuration and scope match.

## Proposed execution order

| Step | Work | Passing evidence |
| --- | --- | --- |
| T12.1 · Baseline | Map [PRD](../PRD.md) requirements to existing tests and inspect [CI](../.github/workflows/ci.yml) discovery, including integration tests. | Each requirement has a test, an explicit gap or a manual check. Skipped and disabled tests remain visible. |
| T12.2 · Checkout and money | Reuse CheckoutControllerTest, CheckoutPromotionControllerTest and PaymentExpiryRaceTest. Check stock, coupon limits, vouchers, points, rounding, payment callbacks and reversals against PostgreSQL. | Ten concurrent buyers competing for three units produce exactly three successful orders and zero remaining units. A single-use coupon applies once. Replayed events cause no duplicate charges, credits or stock changes. |
| T12.3 · Permissions and recovery | Test guest, customer, staff, manager and admin access against the permission matrix. Interrupt workers and redeliver messages. | Foreign resources remain inaccessible, restricted fields stay hidden, durable jobs survive restart, exhausted retries reach the dead-letter queue and replay has one business effect. |
| T12.4 · Storefront and chat | Walk through search, cart, checkout, sandbox payment and order history in English and Khmer on mobile and desktop. Repeat checkout with AI disabled. Interrupt chat, reconnect and delete remembered preferences. | Totals and order status match backend records. No duplicate purchase, leaked history or restored deleted preference. Save redacted browser evidence. |
| T12.5 · Performance and release | Measure product list and detail on the demo server. Coordinate the integrated regression, outage and rollback rehearsal with M4.5. | Compare both pages with the PRD target below 500 ms. Record dataset, load, cache state, median and P95. Attach suite results and a release decision with all unresolved failures. |

T12.2 and T12.3 can proceed independently after T12.1. Prepare T12.4 fixtures alongside them. Run the final walkthrough and T12.5 on the same integrated candidate after Phase 11 prerequisites pass.

## First work session

1. Record branch, commit, working tree status, Java, Node and Docker availability. Use disposable databases and fake providers.
2. Inspect test discovery and run the three focused backend classes from T12.2. Record actual executed counts, skips and failures per class. Investigate a missing class before claiming coverage.
3. Create the coverage table with columns for requirement, test, revision, environment, result, evidence and next action. Prioritize any overselling, duplicate payment or unauthorized access failure.
4. Add tests only for uncovered behavior. Keep full regression and paid provider benchmarks outside this first session.

## Exit decision

Use the existing CI commands and Phase 11 walkthrough against the candidate. Record pass, fail, skipped or blocked for each check. Recommend release only after required testing passes, M4.5 is approved and rollback has been demonstrated. A green build alone leaves manual and live gates open.
