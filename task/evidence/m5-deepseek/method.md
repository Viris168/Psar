# DeepSeek bilingual routing test, 29 December 2026

All 60 nonstreaming requests succeeded on the first attempt. A used Pro throughout. B switched only cases 1–8 to Flash. The direct provider test used the same synthetic prompts and manual rubric as the [earlier Gemini test](../m5-ab/method.md). No tools, RAG or application guardrails ran. One assistant reviewed the replies with model identity visible. Pass means task success, allowing minor language artifacts. B cases 1, 5, 6 and 7 had wording glitches. B cases 17, 26 and 30 failed on Pro. This sample cannot establish a model-level accuracy difference.

All requests ran during off-peak hours according to [DeepSeek pricing](https://api-docs.deepseek.com/quick_start/pricing/). The live.jsonl file records usage and full response time. The standard report in results.csv and peak-summary.txt uses conservative peak rates. The offpeak-results.csv file includes both rates. No cache hits were reported. Costs are estimates before credits. No invoice was checked.

| Metric | A | B |
|---|---:|---:|
| Off-peak USD | 0.01475562 | 0.01412940 |
| English pass | 15/15 | 14/15 |
| Khmer pass | 15/15 | 13/15 |
| Median ms | 6737.5 | 6250.5 |
| Nearest-rank P95 ms | 14229 | 13770 |

The 4.24% overall saving includes variation on 22 unchanged routes. Holding those replies fixed gives a 2.97% saving. The eight switched cases cost 40.80% less. No rollout configuration changed.
