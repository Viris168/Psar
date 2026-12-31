# Live acceptance environment · 30 December 2026 UTC

Started at 05:19:37 on task11/agent-a-chat, c462099 plus existing working changes, including untracked DeepSeek, adaptive limits, aliases and diagnostics. The live JVMs used pre-fix classes. The later regression build used a separate copy of backend sources. No simultaneous Maven writes shared a target. No .env edit, promotion, full regression, 450-case run or M4.5 activity.

| Check | Result |
|---|---|
| Host | Linux x86-64, 74 GiB free disk, 15 GiB RAM with 7.9 GiB available at preflight |
| Docker | Engine 29.6.1, Compose v5.2.0. Sandbox denied initial socket and network access. Approved runs succeeded. |
| PostgreSQL | Two disposable databases. Live Flyway schema on PostgreSQL 16.16, vector 0.8.7, separate from Agent A. |
| Redis | Isolated redis:7-alpine PONG and verified reference and embedding operations |
| Broker | Existing RabbitMQ 4.4.1 management image passed diagnostics ping. No messages sent. The [fixture](bilingual-method.md) invoked the indexing worker directly. |
| Embeddings | Local port initially closed. Disposable CPU Ollama image psar-m3-ollama-cpu:0.40.26, existing model volume read-only, embeddinggemma:300m ID 85462619ee72, 768 dimensions. |
| JVM | JBR 25.0.3 for live app, Java 21.0.7 for focused tests, Maven wrapper 3.9.11 |
| Provider | Ignored .env key present. DeepSeek models endpoint returned 401 unauthenticated and both deepseek-v4-pro and deepseek-flash with authentication. Only Pro used. |
| Pricing | Configured Pro 1.32/0.044/3.96 and Flash 0.30/0.006/1.20 USD per million miss/hit/output. Verified against [official prices](https://api-docs.deepseek.com/quick_start/pricing/). See [off-peak snapshot and formula](cost-method.md). |

Three separate Spring servers on loopback shared the isolated ledger and synthetic accounts. A, B and C used ports 45241–45243. An initial bootstrap server migrated the schema and registered customers through the real authentication endpoint. Synthetic credentials were scoped to this environment. Default output 1,024, context 8,192, six retained pairs, timeout 45 seconds, 120 requests per minute for the serial driver. Scheduling, messaging, fast routing, query rewrite, lexical fallback and parallel retrieval off. RAG, cost limits, reranking and grounding on. Both similarity floors were 0.65. See [arm flags and guard](cost-method.md), [dataset checksum](bilingual-questions.sha256) and [checkpoint files](turns/).

Database verification after execution found 91 conversations, 37 local successes, 64 successful Pro requests, one failed Pro request and only the seeded order. Known peak estimates matched the database sum of USD 0.013559480. The sole failure retained USD 0.012793440. Stopped all four temporary servers and the disposable database, Redis and Ollama containers. Existing services and volumes were preserved.
