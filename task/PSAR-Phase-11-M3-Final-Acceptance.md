# Phase 11 M3 live acceptance · FAILED

## Latest M3.17 live run · 29 December 2026

[Final decision](evidence/m3.17/20261229T102037Z/final-summary.md) · [Method](evidence/m3.17/20261229T102037Z/method.md) · [Content review](evidence/m3.17/20261229T102037Z/quality-review.md) · [Retrieval and cache](evidence/m3.17/20261229T102037Z/cache-report.md)

All 300 regression questions and 150 independent questions completed with live indexing and routing. Independent reviewed correctness was 72% English, 56% Khmer and 100% mixed. Post-fix retrieval reached 99%, 76% and 100% respectively. The new 15-case diagnostic passed. It does not replace the failed independent run. Maven verify passed 1,059 tests. Keep M3 open and M4 on hold.

## Historical evidence before this run

**29 December 2026, Asia/Ho_Chi_Minh. Keep M3 open.** The complete retrieval pipeline met the 95% page-recall gate on both corpora. Answer quality and time to first grounded text missed their targets in the measured samples. Gemini quota blocked the rest of the answer evaluation. No M4 work started.

## M3.14–M3.17 follow-up · 29 December 2026 · BLOCKED

[Local selection replay, 300 rows](evidence/m3-answer-replay.csv) used the two previously captured live retrieval files. The ranking inputs and source checks were replayed in memory. No Gemini response was reused or simulated. A call that would require Gemini is marked `needs_provider`. The questions influenced implementation and are now regression data.

| Dataset | Language | Local answers with every required page | Abstained without evidence | Needs provider |
|---|---|---:|---:|---:|
| Fresh | English | 40 | 20 | 10 |
| Fresh | Khmer | 40 | 20 | 10 |
| Fresh | Mixed | 0 | 0 | 10 |
| Original | English | 40 | 20 | 10 |
| Original | Khmer | 50 | 20 | 0 |
| Original | Mixed | 10 | 0 | 0 |

The local path returned required excerpts in 180/220 answerable cases, including all ten previously observed misses. The other 40 await inference. All 80 unsupported cases had empty retrieval. This establishes page coverage on the local path only. It does not measure final answer accuracy, fluency, latency or spend.

148 focused backend checks and 112 frontend tests passed, including controlled provider 429/503 behavior, cache corruption and withdrawal checks, hostile text, conflict detection, parallel preselection with a simulated revision race, resume compatibility, PostgreSQL lexical checks and capture replays. Lint, production build and Compose validation passed. Separate live attempts at PolicyIntegrationTest and PolicyBenchmarkIT stopped during Docker startup. Neither socket allowed access. Gemini DNS resolution failed and there was no local Ollama or application server. Live Redis, parallel pgvector, the authenticated browser matrix and grounded load testing remain unverified on the changes. All following live metrics predate this follow-up.

## How much was tested

The run used branch `task11/agent-a-chat`, base `658be23b7aa28a7d6a521829a4c3c7579fb9b39a` plus the uncommitted worktree. The base commit alone does not reproduce it. The original implementation edits and earlier phase11-m3 evidence remain in place. The two 150-question datasets were unchanged.

| Corpus | Fixture SHA-256 | PDFs and catalog |
|---|---|---|
| [Fresh](evidence/m3-fresh-live-results.csv) | FreshPolicies.java · `285b8b9a1d0a41ce3b6bf988db22b91b82b98db3a80f777d06388f180a814e36` | HOLDOUT, ten two-page English warranty and exchange PDFs, synthetic bilingual category tree |
| [Original](evidence/m3-original-live-results.csv) | PolicyCases.java · `897dfdfd7111846920b45e8699777891ae264ee7943b03f65ebc70974d72adcb` | Ten two-page English return policies, built-in vocabulary and empty category tree |

Both runs uploaded generated PDFs through PolicyDocuments, ran the actual worker directly, checked 20 published vectors, embedded each query with Ollama and queried real disposable PostgreSQL 16 databases. Catalog, audit and actor fixtures isolate the benchmark. The broker, real accounts, web endpoints and browser were checked separately. The live selector used Spring AI and Gemini with server-side visibility and excerpt validation. No replay or lexical-only result is counted as hybrid retrieval.

The script ran with both POLICY_FRESH values. The first fresh run stopped after eight responses on an embedding timeout. After raising the client cap from 5 to 15 seconds, the fresh benchmark stage restarted from the beginning. The original script had to restart after simultaneous recompilation interrupted class loading. Regression builds then used separate source copies. A single synthetic Gemini preflight succeeded with 2 input and 1 output tokens. Both concurrent live runs eventually hit HTTP 429 on the free-tier request quota, reported limit 15. No further Gemini runs were launched. The SDK and Spring retry settings were then limited to one attempt, and the benchmark now spaces calls outside turn timing and records sanitized failures.

## Retrieval

[Five approaches on the same hit lists](evidence/m3-retrieval-comparison.csv) · [No-catalog cases](evidence/m3-alias-retrieval.csv)

The separate provider-free runs covered every question, including the suffixes that Gemini could not evaluate. Recall is the mean fraction of required distinct document pages found in the top five, excluding unsupported questions. The CSV joins the full retrieval measurement and partial live answer by frozen case and checks their order. Version UUIDs belong to the live answer run. Blank answer fields have no measurement.

| Corpus | Language | Keyword | Vector | RRF | Reranked | Complete |
|---|---|---:|---:|---:|---:|---:|
| Fresh | English | 96% | 100% | 83% | 83% | 100% |
| Fresh | Khmer | 100% | 61% | 0% | 0% | 100% |
| Fresh | Mixed | 100% | 25% | 0% | 0% | 100% |
| Original | English | 89% | 100% | 70% | 70% | 100% |
| Original | Khmer | 100% | 50% | 0% | 0% | 100% |
| Original | Mixed | 100% | 100% | 70% | 70% | 100% |

The first and final five-way comparisons agreed except for fresh English keyword-only recall, 93% then 96%. Independent uploads assign new UUIDs used to break equal keyword scores. The alias rule does not match any of these questions, so this variation is not attributed to it.

The archived original baseline was 72% English, 0% Khmer and 100% mixed. The initial live rerun on the supplied worktree already reached 100% across all groups. The 0.65 cosine floor eliminated all required Khmer pages in plain RRF despite strong keyword matches. The complete pipeline can retain corroborated product and policy matches below that floor, then add adjacent evidence. The optional coverage reranker could not restore already-filtered pages. The two main corpora each had zero selected passages on all 40 unsupported questions.

An extra no-catalog probe exposed a gap. Before the change, English recovered 2/3 pages and Khmer 0/3. After the probe became diagnostic, I froze [a second set](evidence/m3-blind-fixtures.csv) with new families, wording, aliases and layouts (SHA-256 `66178e60bfb3dccec9ae18b58c45984292fe312cf494b08daa76f33c670e341c`). I used [development questions](evidence/m3-alias-dev-fixtures.csv) to check an exact mixed-case Latin identifier rule that also requires matching policy terms. Development went from 3/3 English and 0/3 Khmer to 3/3 each. The [first probe](evidence/m3-independent-fixtures.csv) then reached 3/3 each. The second frozen set reached 3/3 each and 0/3 unsupported hits. These small one-page probes do not establish broad coverage of unfamiliar lowercase or Khmer-only names. No thresholds changed.

## Live answers and citation review

| Corpus | Language | Required excerpts present | Unsupported abstentions |
|---|---|---:|---:|
| Fresh | English | 17/23 (73.9%) | 8/8 |
| Fresh | Khmer | 21/22 (95.5%) | 8/8 |
| Fresh | Mixed | 4/4 | — |
| Original | English | 10/10 | 4/4 |
| Original | Khmer | 5/8 (62.5%) | 2/2 |
| Original | Mixed | 1/1 | — |

This measures extractive correctness. The review required the actual returned text to contain the rule and every required condition or exception on the labeled pages. A retrieved page by itself earned no credit. The returned excerpts matched the expected rules on 58/68 answerable turns. All 74 emitted citations matched the ingested version, original text, file and page. Ten answerable turns abstained despite having the required pages. No incorrect rule or fabricated citation was observed among completed cases. The Khmer answers used a Khmer heading with the original English excerpts. Fluent Khmer conclusions remain unverified.

Fresh misses were cases 7, 22, 24, 37, 38, 52 and 54. Four asked in English what to provide for exchange. Original misses were 10, 24 and 25, all Khmer. The original harness retained the final answer but no raw selector text, so these misses cannot conclusively distinguish NONE from rejected output. No prompt tuning on the scored holdout was performed. The 22 unsupported turns all abstained locally without calling Gemini. This does not test the selector against misleading evidence.

Fresh 66 and original 26 failed with HTTP 429. The other 208 unanswered rows were never attempted with Gemini. The 90 completions are ordered prefixes, heavily weighted toward the first few products. The partial ratios cannot certify either language. The six browser/SSE grounded replies and eight interrupted-run responses are excluded from these scores.

## Latency and spend

[Percentiles in milliseconds](evidence/m3-latency-report.csv) · [SSE samples](evidence/m3-sse.csv) · [Usage and cost](evidence/m3-cost-report.csv)

Intel Core i5-11400H, 12 logical CPUs, about 15 GiB host RAM, Docker Desktop desktop-linux with 12 CPUs and 3.65 GiB RAM. CPU Ollama 0.40.26, local image psar-m3-ollama-cpu:0.40.26, embeddinggemma:300m BF16 digest `85462619ee721b466c5927d109d4cb765861907d5417b9109caebc4e614679f1`. Warm-up returned 768 finite numbers with norm 1.000000016. Each main corpus embedded 20 pages before timed queries. PostgreSQL 16.16, pgvector 0.8.7 and Flyway V1–V19 passed on the isolated browser stack. The pipeline used pdfbox3-jtokkit-v1-500-75, raw query text, heading plus original chunk text, 20 candidates per branch, RRF constant 60, top five context, 0.65 both languages, rewrite, optional fallback and reranking off. The selector used gemini-3.5-flash-lite as returned by preflight. A more specific immutable provider revision was unavailable. Configured context 8192 tokens, output 1024, turn timeout 45 seconds.

Each corpus ran serially internally. The live corpora overlapped, with one additional serial browser or SSE probe and concurrent build activity. Retrieval diagnostics overlapped backend regression. This is a local contention measurement. No dedicated staging-load run was completed. Percentiles use nearest ranks. PostgreSQL branch timings came from the two Append children of a second EXPLAIN ANALYZE outside the response timer. RRF and rerank were timed separately on the same candidates. The answer timer includes retrieval and validation but excludes HTTP and SSE. The SSE timer starts before POST and ends at the first nonblank delta or done. Three successful grounded streams had first-text P50 2837 ms and P95/P99 7907 ms. Completion P95 was 7918 ms. The fourth returned AI_UNAVAILABLE after 41234 ms without text. This tiny sample already exceeds three seconds.

The 68 successful benchmark streams reported 8556 input and 100 output tokens. Two additional logical requests failed at quota. SDK-level retries, cache use and usage for browser traffic or failed calls were unavailable. Separately, the abandoned eight-turn run used 999 input and 10 output tokens. The [Google standard text rates](https://aistudio.google.com/docs/pricing#gemini-3.5-flash-lite) checked on the run date were USD 0.30 per million input and 2.50 per million output tokens. At paid rates with no cache discounts, 90 completed questions cost an estimated USD 0.0028168, or USD 0.03130 per thousand and 0.31298 per ten thousand at the same mix. This is a projection, not a bill. Local compute is excluded.

Keep the no-evidence short circuit. Isolate CPU embedding load from builds, warm the model before readiness, and keep quota backoff outside measured turns. Test clearer evidence-selection instructions on development cases before paying for another holdout run. Never skip server validation or cache user-specific answers across identities.

## Integration and release decision

See [recovery and browser evidence](evidence/m3-recovery-report.md). Frontend passed 112 tests in 25 files, lint and production build with a chunk-size warning. The full backend suite passed 1045 tests with no failures, errors or skips on a byte-identical copy of backend/src. The initial 12 NotificationQueueTest setup errors came from the AI memory listener forcing startup despite the global test setting. It now inherits the global default. The tests passed on rerun. A separate checkout run with unavailable AI services also passed. The final diff and untracked files were checked for the project credential. The original evidence files are byte-identical. Temporary services were stopped without volume deletion.

Closure still requires full live answers on the final code, at least 95% correctness and required citations by primary language, complete unsupported coverage, adversarial PDF and user-instruction tests, conflicting evidence, live mixed order handling and proof of no unauthorized leakage or actions. Recheck final browser and outage paths on the final live stack, demonstrate the three-second SSE gate under representative staging load and review the budget. Keep RAG disabled for rollout until the gates pass. Existing documents and volumes were retained.

## Reproduction

Run from the worktree root on Docker Desktop with installed frontend dependencies and the Maven wrapper. Docker Desktop here used the existing checksum-verified CPU image and model volume. Use the matching socket for Testcontainers. The script reads only the key assignment from the ignored project .env. Do not enable shell tracing. Run the provider commands sequentially only when quota is available, stopping on any auth, quota or billing error.

```sh
unset GEMINI_API_KEY
export DOCKER_HOST="unix://$HOME/.docker/desktop/docker.sock"
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
export COMPOSE_PROJECT_NAME=psarm3live OLLAMA_IMAGE=psar-m3-ollama-cpu:0.40.26
export AI_EMBEDDING_MODEL=embeddinggemma:300m AI_CHAT_MODEL=gemini-3.5-flash-lite
POLICY_FRESH=true ./scripts/verify-phase11-m3.sh
# Inspect the result and quota before the next live command.
POLICY_FRESH=false ./scripts/verify-phase11-m3.sh
```

For independent measurements with Ollama already warm, run the following without a Gemini credential. Keep each Maven build in its own worktree or run serially. The Java compiler targeted release 21. The test JVM reported JBR 25.0.3.

```sh
(
  cd backend
  RABBITMQ_PORT=55997 ./mvnw -B test
  for fresh in true false; do
    ./mvnw -B test -Dtest=PolicyBenchmarkIT -Dpolicy.retrievalOnly=true -Dpolicy.fresh="$fresh"
  done
  for fixture in alias-dev independent blind; do
    ./mvnw -B test -Dtest=PolicyBenchmarkIT -Dpolicy.retrievalOnly=true -Dpolicy.fixture="$fixture"
  done
)
(cd frontend && npm test -- --maxWorkers=2 && npm run lint && npm run build)
python3 scripts/report-phase11-m3.py --out backend/target/new-report
```

The report script requires both live result files and separate retrieval files. For this run the two errors were in Maven logs before failure recording was added. I used `--fresh-error HTTP_429 --original-error HTTP_429 --sse task/evidence/m3-sse.csv`. For new runs use only the observed errors and new SSE samples. The exporter refuses to overwrite prior CSVs. The [pre-alias captures](evidence/m3-before-alias/m3-retrieval-comparison.csv) contain the same partial answers paired with the earlier retrieval run. Do not pool the answer samples.

For UI checks, start an isolated Spring server with PostgreSQL, RabbitMQ, Redis, messaging, personal memory, AI and RAG enabled and a dedicated policy directory. Start Vite on 5173. Provide the synthetic passwords through M3_CUSTOMER_PASSWORD, M3_ADMIN_PASSWORD and M3_STAFF_PASSWORD, CHROMIUM_PATH and a NODE_PATH containing playwright-core. Run `node scripts/verify-phase11-m3-browser.cjs`. For the extra checks use `node scripts/verify-phase11-m3-controls.cjs MODE` on an empty synthetic store. Set M3_PDF_DIR to the directory containing seven.pdf and fourteen.pdf. Page one reads “Laptops returns are accepted within seven days of delivery.” (fourteen for the replacement). Page two reads “Laptops return condition: the box must remain unopened.” Run upload, wait for publication, then both, stop, memory, replace, retry if failed, and withdraw. The both and stop modes use live selection. Use the [fault sequence](evidence/m3-recovery-report.md) only on disposable services.
