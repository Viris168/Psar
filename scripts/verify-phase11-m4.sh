#!/usr/bin/env bash
# Scoped checks only. No live model endpoint, RAG benchmark, clean or shared service reset.
set -euo pipefail
cd "$(dirname "$0")/.."
unset GEMINI_API_KEY
export AI_RAG_ENABLED=false AI_ENABLED=false
mode=${1:-offline}
maven=(-o -B)
agent="$HOME/.m2/repository/org/mockito/mockito-core/5.17.0/mockito-core-5.17.0.jar"
if [[ -f "$agent" ]]; then maven+=("-DargLine=-javaagent:$agent"); fi

backend_checks() {
  (cd backend && ./mvnw "${maven[@]}" -Dapp.ai.rag.enabled=false "$@" test)
}
case "$mode" in
  offline)
    # MVC fixture sets its own flags and mocks the provider and policy selector.
    backend_checks '-Dtest=M4ToolAccessTest,M4CacheTimeoutTest,AiConfigTest,ChatControllerTest,MemoryTest,HistoryCacheTest#offlineHistory,ChatLimitsTest,ProviderGuardTest,BoundedToolCallingManagerTest,SalesReportServiceTest'
    backend_checks -Dapp.ai.enabled=false '-Dtest=PaymentSimulationServiceTest,OrderStatusTest,PricingCalculatorTest,KhqrWebhookParserTest'
    (cd frontend && npm test -- \
      src/features/dashboard/DashboardPage.test.tsx src/features/chat/pages/ChatPage.test.tsx \
      src/features/admin/pages/PurchaseApprovalsPage.test.tsx src/features/admin/pages/AdminOrdersPage.test.tsx \
      src/features/admin/pages/AdminOrderDetailPage.test.tsx src/features/checkout/pages/CheckoutPage.test.tsx \
      src/components/payment/KhqrPaymentPanel.test.tsx)
    ;;
  integration)
    docker info --format '{{.ServerVersion}}' >/dev/null || {
      echo 'BLOCKED: Docker required for isolated Testcontainers checks.' >&2
      exit 2
    }
    backend_checks '-Dtest=M2DeliveryTest,M4PurchaseRaceIT,CatalogSearchIntegrationTest,HistoryCacheTest#liveRedisAndPostgres,SessionRedisTest,EpisodeDeliveryTest'
    backend_checks -Dapp.ai.enabled=false '-Dtest=CheckoutOrderEndToEndTest,PaymentSimulationControllerTest,PaymentWebhookControllerTest,AdminOrderControllerTest,DashboardLowStockTest,AdminSalesReportControllerTest'
    ;;
  *) echo 'Usage: scripts/verify-phase11-m4.sh [offline|integration]' >&2; exit 64 ;;
esac
