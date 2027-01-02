# Phase 11 · Focused offline remediation · 2 January 2027

Working tree on `experiment/policy-writer` at 186a16a with pending edits. The [M3.31 review](acceptance/m331-diagnostic/README.md) and the structured experiment cover different paths. Neither result certifies the release candidate.

## Chat comparisons

[OutputBudget](../backend/src/main/java/com/psar/ai/service/chat/OutputBudget.java) asks for missing facts to be acknowledged. Static guidance covers keyboard pricing and connectors, desk lamp placement, umbrella storage and unsupported uses, and lunch box weight and absorption. The latest user turn selects the guidance. The compact fallback preserves the grounding instruction when space permits.

Offline Maven tests passed with zero skips, failures or errors. The focused selection was `ComparisonGuidanceTest` (11), `BoundedReplyTest` (4), `M329LocalLookupTest` (1) and `BoundedChatTest` (5). These verify English and Khmer prompt construction, context bounds and existing routing and streaming behavior. They do not measure generated answers. Review actual comparisons, missing evidence and paraphrases separately before closing M3.

## Isolated structured experiment

The archived practice failures in `bilingual/ai-practice/structured/failures.csv` include 37 related rules without resolution, 19 rejected extractions, 12 unapplied rules, four repair interpretation errors and three misdirected gaps. These are 75 failed turns across repeated prompts.

- For 003-km, [PolicyWriter](../scripts/structured/PolicyWriter.java) shows the current cable repair allowance before any hypothetical next repair. With two used out of three for one purchase, one is available now.
- For 076-en, a verified March 2025 start and the 19-month rule yield October 2026. The decoder ignores an echoed policy duration or exact derived end month. A different unsupported quantity or end date still fails validation.

The new balance assertion failed before the fix. [RuleChecks](../scripts/structured/RuleChecks.java) passed after the changes, including negative cases. Separately, replaying the six stored extractions for these two prompts against the local rules table produced the expected balance or month and a single matching document citation in all six. No model, retrieval service or live benchmark ran. No revised accuracy estimate follows from this sample.

Keep this overlay isolated. Next, examine responses that cite a related rule while omitting the requested decision. Add independent missing-evidence cases before considering promotion. Keep M4.5 blocked pending the existing acceptance criteria.

## T12.2 companion work · 2 January 2027

The isolated [structured writer](../scripts/structured/PolicyWriter.java) now checks for unsupported details within a recognized policy topic. It cites the applicable rule, states what remains unknown in English or Khmer and avoids arithmetic when a counting rule is disputed. Screen protector questions distinguish applying a protector from replacing the screen.

The targeted replay covered 37 previously failed turns across 21 distinct practice prompts in three rotations. The baseline met 0 of 37 content and citation checks. The revised decoder met 37 of 37, including 35 explicit gaps and two protector explanations. [RuleChecks](../scripts/structured/RuleChecks.java) also passed additional paraphrases, ordinary supported questions and a disputed weekend calculation.

The checks use saved extractions, expected text fragments, the localized gap marker and the matching rule document and page. They do not validate retrieval, new model outputs, overall correctness, latency or spending. The patterns are specific to the verified practice corpus and may miss unfamiliar wording or misinterpret mixed questions. No production rollout or benchmark rescore. The other 38 historical failures span four different categories, some already investigated above.

Next, review the remaining rejected extractions with independent examples and audit policy answers for unrelated gap messages. Keep M4.5 blocked.

## T12.3 companion work · 2 January 2027

The [offline replay](../scripts/structured/replay_gaps.py) now accepts `--other` for the remaining 38 turns. Six checks already passed after previous repairs. With the current [experimental decoder](../scripts/structured/PolicyWriter.java), all 38 passed on the same saved extractions. The 37 earlier checks passed again. The two groups cover all 75 previously failed turns, with repeated questions. These are targeted checks against known examples.

| Historical category | Turns | What changed |
| --- | ---: | --- |
| Rejected extraction | 19 | Distinguish copied deadlines from elapsed days. Use a single explicit elapsed business-day count and withhold arithmetic for ambiguous counts. Preserve dated warranty checks. |
| Rule not applied | 12 | Recognize supported warranty, original payment, parts and per-purchase allowance questions when the extraction uses a different label. Clarify unsupported resets. |
| Repair count interpretation | 4 | Separate available repairs from hypothetical future balances. Avoid assuming how a repeat fault is counted. |
| Misdirected gap | 3 | Distinguish a missing serial label from a partly readable one, charger substitution from presentation, and invoice reissue from display. |

The tests check document and page references plus selected required and forbidden text. The reference table for the new checks was corrected to match the verified warranty and modified plug pages. Additional checks cover ambiguous quantities, unrelated questions, partial labels and unresolved substitutions.

The experiment remains separate from the application. Pattern matching may misclassify mixed questions. Correct replay does not establish generalization, new extraction quality, live latency or accuracy. Next, review independent paraphrases and previously correct examples before considering any integration. M4.5 stays open.
