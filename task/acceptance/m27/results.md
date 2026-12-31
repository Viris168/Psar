# M2.7 focused test report

31 December 2026 · `c462099e1f5d8d0a98258cd2f8dad2d8e14cb785` plus working changes · [Acceptance notes](README.md)

**90 passed, 0 failed, 0 errors, 0 skipped.** Maven Surefire and Vitest results below exclude duplicate runs. The combined Docker run passed 17 tests. Separate invocations passed 14 AI-disabled Docker tests, 20 offline checks and 39 React tests. Frontend TypeScript checking and Oxlint on the new test also passed.

| Run | Suite | Passed |
|---|---|---:|
| AI off | `CheckoutOrderEndToEndTest` | 1 |
| AI off | `PaymentSimulationControllerTest` | 6 |
| AI off | `PaymentWebhookControllerTest` | 7 |
| Docker | `CatalogSearchIntegrationTest` | 1 |
| Docker | `CustomerBusinessToolsTest` | 5 |
| Docker | `M27ManagerToolsTest` | 2 |
| Docker | `M27ScreenIntegrationTest` | 4 |
| Docker | `M2DeliveryTest` | 1 |
| Docker | `M4PurchaseRaceIT` | 4 |
| Offline | `ChatControllerTest` | 12 |
| Offline | `M4ToolAccessTest` | 8 |
| React | `ChatPage.test.tsx` | 7 |
| React | `CheckoutPage.test.tsx` | 7 |
| React | `DashboardPage.test.tsx` | 12 |
| React | `M27Screens.test.tsx` | 10 |
| React | `PurchaseApprovalsPage.test.tsx` | 3 |

## Offline selection

All eight M4ToolAccessTest cases and these ChatControllerTest methods ran.

- `auditFailureRollsBackTheOrderAndDecision`
- `bilingualSearchUsesPublicFieldsAndReplaysWithoutRepeatingTheLookup`
- `catalogMissAndMissingTermCannotInventProducts`
- `competingRejectionAndConfirmationReturnTheSameTerminalDecision`
- `fiveSendsReplayOneAnswerAndRejectChangedInputOrRole`
- `inactiveProductsAndLateDemotionsBlockConfirmation`
- `privateEndpointRejectsTamperingAndOtherOwners`
- `rejectedProposalIsTerminal`
- `revokedRoleExpiryAndMismatchedProductCannotExecute`
- `roleChangeDuringGenerationStopsTheReplyBeforeDisclosure`
- `roleMatrixAndInclusiveSalesRanges`
- `twoConfirmationsCommitOnePurchaseAndOneAudit`

## Resolved setup issues

An initial Docker cleanup helper timed out. The combined run started Ryuk successfully. Loading Mockito as a Java agent resolved an offline JVM attachment error. Stubbing the underlying audit service fixed a test setup error where the mandatory transaction interceptor ran during stubbing. The final rollback test exercised the real transaction. A dashboard test parameter type was corrected before the final TypeScript and Vitest runs.
