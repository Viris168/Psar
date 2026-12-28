#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
git rev-parse HEAD
export AI_PROVIDER=gemini
export AI_CHAT_MODEL="${AI_CHAT_MODEL:-gemini-3.5-flash-lite}"
export AI_EMBEDDING_MODEL="${AI_EMBEDDING_MODEL:-embeddinggemma:300m}"
export OLLAMA_BASE_URL="${OLLAMA_BASE_URL:-http://127.0.0.1:11434}"
docker compose --profile rag config -q
(cd frontend && npm test -- --maxWorkers=2 && npm run lint && npm run build)
(cd backend && ./mvnw -B test -Dtest=ChatControllerTest,ChatProviderConfigTest,PolicyTest,PolicyEvaluationTest,MemoryTest,ModuleBoundaryTest)
: "${GEMINI_API_KEY:?Export GEMINI_API_KEY for Gemini passage selection}"
docker compose --profile rag up -d --wait ollama
docker compose --profile rag run --rm ollama-init
docker compose --profile rag exec -T ollama ollama list
# Warm the model before measuring and reject incompatible embeddings.
python3 - <<'PY'
import json, math, os, urllib.request
model = os.environ["AI_EMBEDDING_MODEL"]
body = json.dumps({"model": model, "input": "Return policy", "truncate": False}).encode()
request = urllib.request.Request(os.environ["OLLAMA_BASE_URL"].rstrip("/") + "/api/embed",
                                 body, {"Content-Type": "application/json"})
with urllib.request.urlopen(request, timeout=120) as response:
    result = json.load(response)
vectors = result["embeddings"]
if (result["model"] != model or len(vectors) != 1 or len(vectors[0]) != 768
        or not all(map(math.isfinite, vectors[0])) or not any(vectors[0])):
    raise SystemExit("Embedding model or vector incompatible with PSAR")
print("Ollama ready:", model, "768 dimensions")
PY
cd backend
./mvnw -B test -Dtest=AiMigrationTest,PolicyIntegrationTest,OutboxRelayTest,M2DeliveryTest
./mvnw -B test -Dtest=PolicyBenchmarkIT
