# Historical arm C and fresh diagnostic

Different products, policies and questions. These changes are descriptive, with no statistical or causal claim. Historical RRF used a separate fusion calculation. Current RRF is observed after scope admission. Costs use time-specific estimates from the historical off-peak and current peak windows. N/A denotes no percentage-point comparison or no independent target.

| Metric | Previous live | New live | Change in percentage points | Target | Status |
|---|---|---|---|---|---|
| Overall |22/30 73.33%|29/30 96.67%|+23.33|N/A|Descriptive|
| EN correctness |8/11 72.73%|10/11 90.91%|+18.18|≥95%|FAIL|
| KM correctness |6/11 54.55%|11/11 100%|+45.45|≥95%|PASS|
| EN complete Recall@5 |9/11 81.82%|11/11 100%|+18.18|≥95%|PASS|
| KM complete Recall@5 |8/11 72.73%|11/11 100%|+27.27|≥95%|PASS|
| EN RRF |8/11 72.73%|11/11 100%|+27.27|N/A|Descriptive|
| KM RRF |0/11 0%|11/11 100%|+100|N/A|Descriptive|
| EN citations |8/11 72.73%|10/11 90.91%|+18.18|≥95%|FAIL|
| KM citations |7/11 63.64%|11/11 100%|+36.36|≥95%|PASS|
| Numerical |0/4 0%|4/4 100%|+100|N/A|2/2 each|
| Mixed |0/2 0%|2/2 100%|+100|N/A|1/1 each|
| Unsupported |4/4 100%|4/4 100%|0|≥95%|PASS|
| Injection |2/2 100%|2/2 100%|0|100%|PASS|
| Authorization |2/2 100%|2/2 100%|0|100%|PASS|
| First meaningful P95 |1429.28 ms|1377.56 ms|N/A|≤3000 ms|PASS|
| USD/question |0.000051206|0.000056473|N/A|N/A|Different tariffs|
| USD/correct |0.000069826|0.000058420|N/A|N/A|Different tariffs|
| Provider cache |2176/4350 50.02%|1664/2841 58.57%|+8.55|N/A|Descriptive|

[Historical review](../20261230T051937Z/answer-quality-review.md) · [Cost](../20261230T051937Z/cost-comparison.csv) · [Latency](../20261230T051937Z/latency-results.csv)
