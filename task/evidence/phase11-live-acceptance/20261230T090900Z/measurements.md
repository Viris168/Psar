# Retrieval and latency

| Stage | EN mean | All EN | EN MRR | KM mean | All KM | KM MRR |
|---|---|---|---|---|---|---|
| keyword | 11.0/11 (100.00%) | 11/11 | 0.9545 | 11.0/11 (100.00%) | 11/11 | 0.9545 |
| vector | 11.0/11 (100.00%) | 11/11 | 1.0 | 11.0/11 (100.00%) | 11/11 | 0.8333 |
| rrf | 11.0/11 (100.00%) | 11/11 | 1.0 | 11.0/11 (100.00%) | 11/11 | 0.9545 |
| reranked | 11.0/11 (100.00%) | 11/11 | 1.0 | 11.0/11 (100.00%) | 11/11 | 0.9545 |
| ranked | 11.0/11 (100.00%) | 11/11 | 1.0 | 11.0/11 (100.00%) | 11/11 | 0.9545 |
| complete | 11.0/11 (100.00%) | 11/11 | 1.0 | 11.0/11 (100.00%) | 11/11 | 0.9545 |

Mean is the sum of per-question distinct required-page fractions at five divided by 11. MRR uses the first relevant page in those five, with zero for misses. No reference hits. Keyword and vector show raw SQL branches. RRF shows the actual scoped fusion input to reranking, before exact recovery (ranked) and adjacent context (complete). Historical instrumentation used a separate unscoped fusion calculation. RRF comparisons are descriptive only.

| ms | n | P50 | P95 | P99 |
|---|---|---|---|---|
| first | 30 | 197.410 | 1377.560 | 1554.580 |
| completion | 30 | 212.460 | 1390.370 | 1569.390 |
| retrieval | 28 | 89.602 | 265.418 | 272.138 |
| embed | 28 | 53.163 | 156.213 | 236.213 |
| reference | 28 | 0.809 | 1.134 | 12.128 |
| sql | 28 | 6.59 | 11.922 | 13.731 |
| rank | 28 | 0.609 | 3.7 | 7.326 |
| selection | 21 | 643.448 | 1064.219 | 1453.847 |
| provider | 13 | 917.901 | 1422.366 | 1422.366 |

Nearest ranks from successful streams only. First alphanumeric answer delta from authenticated POST, excluding conversation setup. Completion includes reading the stream to EOF. No failed or interrupted streams. Reference includes lookup and validation. Embedding includes vector cache lookup. SQL covers both searches in one statement. Rank includes fusion and reranking. Selection through validated pages includes any selector call and is timed only when that path reaches the final heading. Provider covers subscription through stream termination. Timings overlap. Standalone keyword, vector, Redis network and separate fusion or rerank times UNKNOWN. Instrumentation adds overhead.
