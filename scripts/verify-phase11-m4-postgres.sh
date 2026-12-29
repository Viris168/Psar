#!/usr/bin/env bash
# Docker-independent business service run. Requires local PostgreSQL 16 with the vector extension.
set -euo pipefail
cd "$(dirname "$0")/../backend"
if ! command -v initdb >/dev/null; then export PATH="$(pg_config --bindir):$PATH"; fi
tmp=$(mktemp -d "${TMPDIR:-/tmp}/psar-m4-pg.XXXXXXXX")
cleanup() {
  if [[ -n "${redis_pid:-}" ]]; then
    kill "$redis_pid" 2>/dev/null || true
    wait "$redis_pid" || true
  fi
  if [[ -e "$tmp/db/postmaster.pid" ]]; then
    pg_ctl -D "$tmp/db" -m fast stop >/dev/null || return 1
  fi
  rm -rf -- "$tmp"
}
trap cleanup EXIT
mkdir "$tmp/backend"
cp -R src pom.xml .mvn mvnw "$tmp/backend/"
cd "$tmp/backend"
# Keep all application code and test assertions intact. Omit the container bean in this temporary copy.
sed -i '/^    @ServiceConnection$/i\    @org.springframework.context.annotation.Profile("!scratch")' src/test/java/com/psar/TestcontainersConfiguration.java
export SPRING_PROFILES_ACTIVE=scratch
export DB_PASSWORD="$(openssl rand -hex 20)" DB_USERNAME="$(id -un)"
initdb -D "$tmp/db" --no-locale -E UTF8 --auth=scram-sha-256 --pwfile=<(echo "$DB_PASSWORD") >/dev/null
echo "unix_socket_directories = ''" >> "$tmp/db/postgresql.conf"
free_port() { python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])'; }
port=$(free_port)
pg_ctl -D "$tmp/db" -l "$tmp/log" -o "-h 127.0.0.1 -p $port" start
export DB_URL="jdbc:postgresql://127.0.0.1:$port/postgres"
unset GEMINI_API_KEY BAKONG_API_TOKEN CLOUDINARY_URL
export AI_PROVIDER=ollama AI_ENABLED=false AI_RAG_ENABLED=false APP_MESSAGING_ENABLED=false BAKONG_MODE=fake
agent="$HOME/.m2/repository/org/mockito/mockito-core/5.17.0/mockito-core-5.17.0.jar"
opts=(-o -B)
if [[ -f "$agent" ]]; then opts+=("-DargLine=-javaagent:$agent"); fi
if [[ "${1:-store}" == redis ]]; then
  # Never point the eviction and pause tests at shared Redis. Verify the child owns its port.
  redis_port=$(free_port)
  redis-server --bind 127.0.0.1 --port "$redis_port" --save "" --appendonly no --dir "$tmp" \
    --maxmemory-policy allkeys-lru >"$tmp/redis.log" &
  redis_pid=$!
  for i in {1..50}; do
    grep -q 'Ready to accept connections' "$tmp/redis.log" && break
    sleep 0.1
  done
  grep -q 'Ready to accept connections' "$tmp/redis.log" && kill -0 "$redis_pid" || exit 1
  # Swap container setup only, keeping assertions and native pause/eviction semantics.
  cd src/test/java/com/psar/ai
  sed -i '/try (var pg = new PostgreSQLContainer/,/var db = new DriverManagerDataSource/c\        { var db = new DriverManagerDataSource(System.getenv("DB_URL"),System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"));' HistoryCacheTest.java
  sed -i '/var pause = redis.execInContainer/,/assertThat(pause.getStdout()/c\                assertThat(admin.clientPause(2500)).isEqualTo("OK");' HistoryCacheTest.java
  sed -i '/try (var redis = new GenericContainer/,/redis.start();/c\        {' service/memory/SessionRedisTest.java
  sed -i "s/redis.getHost(),redis.getMappedPort(6379)/\"127.0.0.1\",$redis_port/g" HistoryCacheTest.java service/memory/SessionRedisTest.java
  cd "$tmp/backend"
  ./mvnw "${opts[@]}" '-Dtest=HistoryCacheTest#liveRedisAndPostgres,SessionRedisTest' test
  exit 0
fi
./mvnw "${opts[@]}" -Dtest=CatalogSearchIntegrationTest,M2DeliveryTest,M4PurchaseRaceIT,CheckoutOrderEndToEndTest,PaymentSimulationControllerTest,PaymentWebhookControllerTest,AdminOrderControllerTest,DashboardLowStockTest,AdminSalesReportControllerTest test
