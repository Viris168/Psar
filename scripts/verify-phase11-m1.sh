#!/usr/bin/env bash
# Run from any directory. Uses isolated containers and only synthetic embedding inputs.
set -euo pipefail
cd "$(dirname "$0")/../backend"
./mvnw -B test -Dtest=HistoryCacheTest,SessionRedisTest,AiMigrationTest,EpisodeDeliveryTest,OutboxRelayTest,ChatControllerTest,MemoryTest
: "${AI_EPISODE_MODEL:?Set AI_EPISODE_MODEL to the intended 768-dimensional Ollama model}"
./mvnw -B test -Dtest=EpisodeCalibrationIT
