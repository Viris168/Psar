# Live acceptance method

Base `658be23b7aa28a7d6a521829a4c3c7579fb9b39a`, branch `task11/agent-a-chat`. The worktree already contained M3.14–16. The initial tracked diff SHA-256 was `15220b34b1223e3e13c550392ec4809a115f174f80285467aaba85d819f670fd`. See initial-status.txt, final-status.txt and source.sha256 for uncommitted files. No commit or push. Times in the directory name are UTC.

Docker Desktop desktop-linux, 12 vCPUs and 3,919,380,480 bytes memory. Host i5-11400H, 12 threads, Linux 7.0.11, JBR 25.0.3, Maven 3.9.11, Node 24.17.0. Shared workstation, other services running. Observed CPU saturation during a browser burst and load average 8.61, 4.65, 2.84. Ollama used about 750 MiB during that snapshot. No dedicated staging isolation. Frontend and full verification ran outside the timed model and retrieval runs.

PostgreSQL 16 pgvector 0.8.7, Flyway V1–V19, Redis 7, RabbitMQ 4, local CPU image psar-m3-ollama-cpu:0.40.26, embeddinggemma:300m digest 85462619ee721b466c5927d109d4cb765861907d5417b9109caebc4e614679f1. Gemini model lookup succeeded using the ignored .env assignment. Model gemini-3.5-flash-lite, context 8192, output limit 1024, 45s timeout. No billing changes. Real provider used only on synthetic inputs.

## Benchmarks

Each corpus used its own migrated Testcontainers database and 10 synthetic two-page PDFs. Worker indexing ran synchronously with real Ollama and pgvector. The catalog and actor resolver were fixtures. Only fresh supplied storefront categories. Query threshold 0.65 both languages, 20 candidates per branch, RRF k=60, top five with adjacent context. Optional fallback, rewrite and rerank disabled. Live answers used serial retrieval without Redis. Capture signature is a compatibility digest, not an authenticity guarantee. Pacing of 5000 ms follows provider calls outside the timer. The Java answer timer includes retrieval and validation but excludes HTTP. Only rows marked SSE measure client POST to first nonblank delta and done. Times use nearest ranks. An application admission rejection has no first text.

The first two captures under attempt1 and attempt2 share 29 completed rows. Both stopped after an unusable provider selection. Raw generated selections were not logged, so the precise format of those failures is unknown. The parser now accepts a complete comma-separated list of bracketed numeric labels and still rejects prose, duplicates and out-of-range values. A new signature started from zero. A real HTTP 503 on fresh 139 was preserved in fresh-interruption.jsonl. A single resume restored 138 completed rows. Old attempts and the 503 are excluded from the completed-run costs. Historical and matched usage compare identical completed questions only. SDK streaming usage has no separate thinking or cached counts here. Costs use [standard text pricing](https://aistudio.google.com/docs/pricing#gemini-3.5-flash-lite) at USD 0.30 input and 2.50 output per million tokens, without cache discounts, local compute, browser, SSE, failure or replay costs. Estimates are not invoices.

## Scoring

For each supported case, require the named document, every required page, exact original content of each cited passage, and no other product. The benchmark also checks the citation identity against indexing originals. Review the question against the returned rule, exceptions, conclusion and duration. In content-review.csv eight numerical scenario answers give a limit without resolving the requested comparison. Score them incorrect even when citation coverage is complete. Direct requests for a rule, deadline, exclusion or start date can be answered by the original clause. A two-page policy question requires both. Khmer duration labels were checked against source numbers and units. English-only conditions remain a readability limitation. These scores do not certify independent native-speaker comprehension. Explicit insufficient evidence is credited only on unsupported questions.

The holdout is frozen in fixtures.sha256. Rows 3 and 18 have identical ambiguous text with incompatible expected products. Both remain in the denominators. The English PDFs contain no mapping for the Khmer-only aliases. These are meaningful failure modes and also limit the validity of treating every row as answerable. Repeated phrasing limits independence. Post-fix retrieval and the separate new sample must not replace these live scores.

## Reproduction

Run from the project root with the project key only in .env and an isolated Docker project. Use an empty absolute output directory. To avoid repeating compilation use POLICY_PRECHECKED=true only after running the frontend and backend separately. A nonzero Maven result can mean the gate failed after producing all rows. Check the failure before continuing. Use POLICY_RESUME=true only for compatible interrupted captures.

```sh
unset GEMINI_API_KEY
export DOCKER_HOST="unix://$HOME/.docker/desktop/docker.sock"
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
export COMPOSE_PROJECT_NAME=psarm3live OLLAMA_IMAGE=psar-m3-ollama-cpu:0.40.26
export AI_EMBEDDING_MODEL=embeddinggemma:300m AI_CHAT_MODEL=gemini-3.5-flash-lite
(cd frontend && npm test -- --maxWorkers=2 && npm run lint && npm run build)
(cd backend && RABBITMQ_PORT=55997 ./mvnw -B verify)
export POLICY_PRECHECKED=true POLICY_INTERVAL_MS=5000 POLICY_OUTPUT="$(mktemp -d)"
POLICY_FRESH=true ./scripts/verify-phase11-m3.sh
POLICY_FRESH=false ./scripts/verify-phase11-m3.sh
D=task/evidence/m3.17/20261229T102037Z
sha256sum -c "$D/fixtures.sha256"
python3 -c 'import csv,json,sys;json.dump(list(csv.DictReader(open(sys.argv[1]))),sys.stdout)' "$D/independent-holdout.csv" >"$POLICY_OUTPUT/data.json"
POLICY_DATA="$POLICY_OUTPUT/data.json" POLICY_FRESH=false POLICY_FIXTURE=holdout ./scripts/verify-phase11-m3.sh
```

For the untouched diagnostic concatenate the parsed rows of untouched.csv, punctuation.csv and shipping.csv in order and use POLICY_FIXTURE=untouched. For A/B/C/D set cache and parallel to false/false, true/false, false/true and true/true. Use a new Redis instance per enabled mode, AI_REDIS_ENABLED=true, AI_REDIS_PORT pointing to its loopback port, POLICY_RETRIEVAL_ONLY=true, POLICY_REPEAT=true and separate POLICY_OUTPUT subdirectories A through D. Run true then false for POLICY_FRESH. Each repeated pass uses the same index. Cold means empty query cache with warmed model, not model startup. Search branch times use a second EXPLAIN ANALYZE outside the measured turn. Parallel preselection is included in end-to-end retrieval but not the profiled lexical branch. RRF and optional rerank are timed diagnostics on the same hits. Reference hits skip branch work. Use python3 scripts/report-phase11-m317.py INPUT NEW_OUTPUT with content-review.csv in NEW_OUTPUT for the reviewed scores on these specific captures. Do not transfer those judgments to changed answers.
