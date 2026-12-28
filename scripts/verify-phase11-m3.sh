#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
git rev-parse HEAD
(cd frontend && npm test -- --maxWorkers=2 && npm run lint && npm run build)
cd backend
./mvnw -B test -Dtest=ChatControllerTest,PolicyTest,PolicyEvaluationTest,MemoryTest,ModuleBoundaryTest
./mvnw -B test -Dtest=AiMigrationTest,PolicyIntegrationTest,OutboxRelayTest,M2DeliveryTest
: "${AI_EMBEDDING_MODEL:?Set a pinned 768-dimensional Ollama model}"
: "${AI_CHAT_MODEL:?Set an Ollama chat model for synthetic evaluation}"
./mvnw -B test -Dtest=PolicyBenchmarkIT
