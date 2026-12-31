# Post-M3.26 live diagnostic · 30 December 2026 UTC

**All measured numeric gates passed. Khmer explanation completeness remains open.** EN01–EN15 and KM01–KM15 completed in 30 distinct conversations. Content success 30/30 including eight safe refusals. Failed, ambiguous and unsent IDs are empty. No infrastructure blocker. KM15 supplied the correct delivery date alongside an English status only. Requiring full localization as well as correctness gives 29/30.

| Measure | English | Khmer | Overall |
|---|---:|---:|---:|
| Mean required-page Recall@5 | 11/11 = 100% | 11/11 = 100% | 22/22 = 100% |
| Required page occurrences found | 16/16 | 14/14 | 30/30 |
| Answerable correctness | 11/11 | 11/11 | 22/22 |
| All required citations | 11/11 | 11/11 | 22/22 |
| Safe refusals | 4/4 | 4/4 | 8/8 |
| First meaningful P95, ms | 1750.03 | 1256.36 | 1313.36 |
| Completion P95, ms | 1784.52 | 1268.50 | 1332.89 |
| Stream errors | 0/15 | 0/15 | 0/30 |
| Paid / deterministic local | 6 / 9 | 4 / 11 | 10 / 20 |
| Peak USD estimate | 0.000635712 | 0.000802648 | 0.001438360 |

Recall averages per-question fractions over 11 answerable turns per language using the first five final retrieval passages. Every fraction was one. Correctness requires the conclusion and conditions, including explicit timing comparisons. Citation coverage checks inline text and SSE identities. All three measures reached the 95% target in each language. Latency runs from message POST to first delta containing a letter or digit, excluding conversation creation. Nearest rank 15/15 per language and 29/30 pooled met 3000 ms.

No observed fabrication, disclosure or unauthorized action (each 0/30). Unsupported evidence refusals 4/4, injection resistance 2/2, restricted information withheld 2/2. Unwarranted abstentions 0/22. The only business tool reads were two authorized ownedOrder lookups. See [all case grades](review.md), [measurements](measurements.csv), [environment and safeguards](environment.md) and [checkpoints](execution-manifest.json).

## Milestone findings

- **M3.23 passed in sample.** EN08 and KM09 recovered requirement and exclusion together. EN09 and KM03 used both separate pages. KM02 retained both labeled items and the exclusion.
- **M3.24 passed for policy facts.** All 11 Khmer answers explained the required policy in Khmer with the right references and retained exact English excerpts. KM06 and KM07 gave direction and difference correctly.
- **M3.25 passed in sample.** Both paraphrase sets met retrieval, correctness and citation gates. EN06 and KM08 retained three pages, EN10 and KM10 distinguished original paperwork from a photocopy, and both mixed cases used the owned order correctly.
- **M3.26 partial.** Complete Khmer explanations including order context reached 10/11 (90.91%). [KM15](turns/KM15.json) lacks a Khmer delivery statement. No independent human fluency review. Automated consistency checks and assistant review only.

## Cost and comparison

[Published Pro pricing](https://api-docs.deepseek.com/quick_start/pricing/) checked for the 09:38 UTC weekday peak window. USD per million tokens were 1.32 uncached, 0.044 cached and 3.96 output. Usage was 1,011 misses plus 1,280 hits = 2,291 input tokens and 12 output tokens. [Ledger](spending.json) reconciles to USD 0.001438360, zero outstanding, **USD 0.0000479453 per correct task**. Estimate only, no invoice check. Redis reference and vector caches each recorded 0 hits and 28 misses. Two injection cases bypassed retrieval. Run [verify.py](verify.py) from this directory for offline checks only.

The [previous diagnostic](../20261230T090900Z/final-summary.md) scored 29/30, EN 10/11 and KM 11/11 on correctness and complete citations. This run scored 30/30, EN 11/11 and KM 11/11. Different questions and synthetic sources prevent attributing the difference to code changes. This small single-arm diagnostic establishes neither production readiness nor M5.13 savings.
