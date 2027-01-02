# M3.32 bilingual live check · 2 January 2027

Candidate `7dea947` failed the focused acceptance check. Keep rollout blocked. This is a sequential synthetic diagnostic of the current chat path, with live DeepSeek V4 Pro and isolated PostgreSQL, Redis and Ollama. It does not cover the independent full RAG corpus, concurrent load, adversarial access or independent Khmer review.

| Language | Completed | First text within 3 seconds | Median ms | P95 ms |
|---|---:|---:|---:|---:|
| Khmer | 9/11 | 6/11 | 2,909 | 5,143 |
| English | 5/5 | 5/5 | 1,708 | 2,462 |

Nearest-rank timing includes partial streams and excludes the one request without text. Completion differs from correctness. Three local Khmer policy answers matched the required answer and page citation. Of seven Khmer provider calls, three showed first text within three seconds. The five English questions covered general comparisons and definitions only.

## Failures and review

- 04 failed before transport. The test schedule assumed a 200-token definition. The actual classifier returned COMPLEX with a 1,000-token allowance. The SQL guard rejected the mismatched reservation. No provider trace or ledger row exists. Retain the manifest hold conservatively.
- 05–07 and 15–16 also classified as complex. These paraphrases missed the concise definition route. The splash-resistance reply overgeneralized use in rain and sweat. The English definitions were much longer than needed.
- 09 returned AI_OUTPUT_INCOMPLETE. DeepSeek stopped normally at 402 of 500 output tokens. The local output estimator rejected the tail. The partial keyboard comparison left the requested pricing and connector uncertainty unresolved. Test local Khmer estimation against actual provider usage before changing limits.
- 08 and 10–11 addressed storage, weight and desk space. Review absolutes about desk footprint. In English, 12 inferred faster opening from umbrella style and 13 overstated the need for a padded sleeve. The lamp answer distinguished edge mounting from a desktop base.
- Before the next live evaluation, validate the entire schedule against the compiled classifier and effective settings, then test paraphrase routing and overflow offline.

## Accounting

All 16 distinct positions are closed. After each stop I started a separate batch of untouched positions only, without retrying failed questions. The original 200-token expectations were corrected for unattempted complex definitions. Compare the [original schedule](../../evidence/phase11-live-acceptance/m332-diagnostic/schedule.json), [second batch](../../evidence/phase11-live-acceptance/m332-remaining/schedule.json) and [final batch](../../evidence/phase11-live-acceptance/m332-final/schedule.json). The three business snapshots matched their respective baselines.

The 12 provider usage records matched their ledger rows and peak-price estimates. The [second ledger](../../evidence/phase11-live-acceptance/m332-remaining/ledger-final.json) includes 09 as failed but settled at USD 0.001986600. Its pending manifest reservation is superseded for accounting by the settled row. The second batch totaled USD 0.007629600 and the [final batch](../../evidence/phase11-live-acceptance/m332-final/ledger-final.json) USD 0.004820024. Total new estimated usage USD 0.012449624 plus the 04 hold USD 0.011605440 remains within USD 0.18. Prior exposure USD 0.066007392 plus these amounts gives USD 0.090062456 under USD 0.50. Existing holds unchanged. Provider invoice unverified.
