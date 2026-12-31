# Retrieval performance and cache validation

Each cell gives nearest-rank P50 / P95 / P99 in ms over 300 requests, 150 fresh then 150 original across two separate processes. Each process repeated all questions. Models were warm, thresholds and corpus fixed. No paid calls. Only retrieval was timed. See latency-report.csv for per-corpus stages and retrieval-comparison.csv for language breakdowns.

| Mode | Cold | Repeat | Repeat reference hits | Repeat embedding hits |
|---|---|---|---|---|
| A sequential | 91 / 173 / 289 | 84 / 166 / 191 | off | off |
| B Redis | 136 / 230 / 369 | 24 / 32 / 51 | 220/300 | 80/80 |
| C parallel | 154 / 231 / 292 | 139 / 214 / 274 | off | off |
| D both | 183 / 288 / 374 | 25 / 55 / 67 | 220/300 | 80/80 |

Each isolated Redis instance reported 300 keyspace hits and 680 misses. The first pass missed 300 reference and 300 vector reads. The repeat pass missed 80 references for empty retrievals, which are deliberately not cached. The 220 reference hits bypassed vector lookup. Each enabled mode avoided 300 of 600 embeddings overall. The fixed corpora did not change during timing. There were zero intentional invalidations during the comparison. No production invalidation counter was available.

All 2,400 results matched baseline document and page sets, ignoring random UUIDs and ordering. Recall@5 on supported English, Khmer and mixed stayed at 100% in each pass. Equivalent sources do not prove equal generated answers. No Gemini or SSE timings are attributed to modes B–D. A reporting bug counted skipped branch work as zero recall on reference hits. The exporter excludes those timing samples and the Java diagnostic now excludes hits from branch denominators. Final pipeline recall was unaffected.

Leave both flags disabled. This repeated workload improves with cache, but cold P95 regressed by 57 ms and real hit distribution is unknown. Parallel selection added queries and lost time on this host. No demonstrated end-to-end latency improvement under representative traffic.
