#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
git rev-parse HEAD
export AI_PROVIDER=gemini
export AI_CHAT_MODEL="${AI_CHAT_MODEL:-gemini-3.5-flash-lite}"
export AI_EMBEDDING_MODEL="${AI_EMBEDDING_MODEL:-embeddinggemma:300m}"
export OLLAMA_BASE_URL="${OLLAMA_BASE_URL:-http://127.0.0.1:11434}"
# The long-running parent shell may still contain a revoked key. Only parse this
# assignment, never execute .env as shell code or echo its contents.
if [[ -f .env ]]; then
  set +x
  GEMINI_API_KEY="$(python3 - <<'PY'
from pathlib import Path
import os, re, shlex
values = []
for line in Path(".env").read_text().splitlines():
    match = re.fullmatch(r"\s*(?:export\s+)?GEMINI_API_KEY\s*=(.*)", line)
    if match:
        fields = shlex.split(match[1], comments=True)
        if len(fields) > 1:
            raise SystemExit("Invalid GEMINI_API_KEY assignment in .env")
        values.append(fields[0] if fields else "")
if len(values) > 1:
    raise SystemExit("Duplicate GEMINI_API_KEY in .env")
print(values[0] if values else os.getenv("GEMINI_API_KEY", ""))
PY
)"
fi
# Keep the credential out of frontend dependencies and unrelated test processes.
export -n GEMINI_API_KEY
docker compose --profile rag config -q
if [[ "${POLICY_PRECHECKED:-false}" != true ]]; then
(cd frontend && npm test -- --maxWorkers=2 && npm run lint && npm run build)
(cd backend && ./mvnw -B test -Dtest=ChatControllerTest,ChatProviderConfigTest,PolicyTest,PolicyReliabilityTest,ProviderGuardTest,PolicyVocabularyTest,PolicyEvaluationTest,MemoryTest,ModuleBoundaryTest,ChatLimitsTest,AiConfigTest,BoundedToolCallingManagerTest,AiContractTest)
(cd backend && ./mvnw -B test -Dtest=AiFixturesTest,AiMigrationTest,PolicyIntegrationTest,OutboxRelayTest,M2DeliveryTest,CatalogSearchIntegrationTest,HistoryCacheTest,SessionRedisTest,EpisodeDeliveryTest,CheckoutOrderEndToEndTest)
fi
docker compose --profile rag up -d --wait ollama
docker compose --profile rag exec -T ollama ollama show "$AI_EMBEDDING_MODEL" >/dev/null || docker compose --profile rag run --rm ollama-init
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
# Use the new corpus by default. Preserve the original captures for offline replay.
fresh="${POLICY_FRESH:-true}"
if [[ "$fresh" != true && "$fresh" != false ]]; then
  echo "POLICY_FRESH must be true or false" >&2
  exit 2
fi
if [[ "${POLICY_RETRIEVAL_ONLY:-false}" == true ]]; then
  echo "Retrieval diagnostic only. Answer and latency acceptance remain open."
  exec ./mvnw -B test -Dtest=PolicyBenchmarkIT -Dpolicy.fixture="${POLICY_FIXTURE:-}" -Dpolicy.fresh="$fresh" -Dpolicy.retrievalOnly=true -Dpolicy.repeat="${POLICY_REPEAT:-false}"
fi
: "${GEMINI_API_KEY:?Export GEMINI_API_KEY for Gemini passage selection}"
export GEMINI_API_KEY
./mvnw -B test -Dtest=PolicyBenchmarkIT -Dpolicy.fixture="${POLICY_FIXTURE:-}" -Dpolicy.fresh="$fresh" \
  -Dpolicy.resume="${POLICY_RESUME:-false}" -Dpolicy.intervalMs="${POLICY_INTERVAL_MS:-5000}"
