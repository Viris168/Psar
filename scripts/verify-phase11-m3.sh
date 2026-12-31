#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
git rev-parse HEAD
set +x
read_setting() {
  python3 - "$1" <<'PY'
from pathlib import Path
import os, re, shlex, sys
name = sys.argv[1]
values = []
for line in Path(".env").read_text().splitlines() if Path(".env").exists() else []:
    match = re.fullmatch(r"\s*(?:export\s+)?" + re.escape(name) + r"\s*=(.*)", line)
    if match:
        fields = shlex.split(match[1], comments=True)
        if len(fields) > 1 or values:
            raise SystemExit("Invalid or duplicate " + name + " in .env")
        values.append(fields[0] if fields else "")
print(values[0] if values else os.getenv(name, ""))
PY
}
configured=$(read_setting AI_PROVIDER)
export AI_PROVIDER="${AI_PROVIDER:-${configured:-deepseek}}"
case "$AI_PROVIDER" in
  deepseek) key_name=DEEPSEEK_API_KEY; default_model=deepseek-v4-pro ;;
  gemini) key_name=GEMINI_API_KEY; default_model=gemini-3.5-flash-lite ;;
  *) echo 'Select deepseek or gemini for policy evaluation' >&2; exit 2 ;;
esac
if [[ "$configured" == "$AI_PROVIDER" ]]; then
  configured_model=$(read_setting AI_CHAT_MODEL)
  default_model="${configured_model:-$default_model}"
fi
export AI_CHAT_MODEL="${AI_CHAT_MODEL:-$default_model}"
export AI_EMBEDDING_MODEL="${AI_EMBEDDING_MODEL:-embeddinggemma:300m}"
export OLLAMA_BASE_URL="${OLLAMA_BASE_URL:-http://127.0.0.1:11434}"
if [[ "${POLICY_RETRIEVAL_ONLY:-false}" != true ]]; then
  key_value=$(read_setting "$key_name")
  [[ -n "$key_value" ]] || { echo "Set $key_name in .env" >&2; exit 2; }
fi
unset GEMINI_API_KEY DEEPSEEK_API_KEY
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
export "$key_name=$key_value"
./mvnw -B test -Dtest=PolicyBenchmarkIT -Dpolicy.fixture="${POLICY_FIXTURE:-}" -Dpolicy.fresh="$fresh" \
  -Dpolicy.resume="${POLICY_RESUME:-false}" -Dpolicy.intervalMs="${POLICY_INTERVAL_MS:-5000}"
