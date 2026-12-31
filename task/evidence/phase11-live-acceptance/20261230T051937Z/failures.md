# Failure register

## Original independent evaluation · all arms

These eight cases failed in A, B and C. The [individual reviews](answer-quality-review.md) and [traces](retrieval-results.csv) preserve the original results. Selector output was not logged, so rejection mechanisms inferred from code are distinguished from observed stages.

| Case | Observed failure and likely cause |
|---|---|
| EN06 | Abstained with both pages present. Date grammar missed the event pair and the condition matcher missed the exclusion. Exact selector decision unknown. |
| EN07, KM06 | Pronoun matching selected mixed order lookup without an order. The policy topic lost product and elapsed time. |
| EN15, KM15 | Order delivery was verified. The privacy-preserving mixed query omitted the trade name and detailed conditions. No final warranty or returns evidence. |
| KM02 | Correct raw top page dropped at fusion. Khmer free-of-charge phrasing activated a fee concept that failed exact English recovery. |
| KM07 | Correct operands and relation, missing the requested three-day difference. |
| KM09 | Two pages recovered but no final answer. The full-rule check missed the exclusion wording. |

KM11 also prompted unnecessarily for an order ID but explicitly abstained without inventing a service. All six successful answerable Khmer outputs depended on English excerpts. The configured similarity floor left no Khmer answerable RRF candidates. Exact scope recovery accounted for all eight retrieved Khmer page sets.

## Additional conversation and cost gates

[Multi-turn review](cost-method.md) records MT01, MT02, MT04 and MT12 missing catalog access, MT03 cutoff and unknown charge, MT05 missing definition, MT07 unsupported response to a covered exclusion and MT10 wrong page for paperwork. MT05 and MT06 exceeded three seconds to first text, dominated by retrieval. The cause of the retrieval stalls was not isolated. Six eligible chat pairs never accumulated. Cost per correct answer rose in both treatments. The 50,005-product alias probe scanned the full table.

## Post-run regression evidence only

Explicit scoped product policy questions now take precedence over pronoun-only order follow-ups. Explicit order references still use ownership checks. Same-unit comparisons now include the magnitude of a nonzero difference. The tests use independent examples. No question-specific translations or answer changes were applied. The live runs retained their original classes.

In a separate backend copy, the [first test attempt](regression-first-attempt.txt) encountered Mockito self-attachment restrictions. The approved retry of the same five suites passed [80/80](regression-results.txt) with no skips, failures or errors using ./mvnw -o test -Dtest=OrderQuestionTest,ChatControllerTest,PolicyTargetedFixTest,PolicyTest,PolicyReliabilityTest. These overlap the earlier suites and are counted separately. No live regression slots remained after 102 attempts. The fixes have no independent live score. Broader semantic coverage, mixed-order product identification and generation limits remain open.
