# Task Cards — Card payments through ABA PayWay (3 agents in parallel)

Customers can pay an order (and a membership plan) **by card** — Visa, Mastercard, UnionPay, JCB — on
**ABA PayWay's hosted checkout**. Card numbers never reach our server: the browser posts a signed form to PayWay,
the customer types the card there, PayWay tells us the result and we **always confirm it with PayWay's
Check Transaction API** before an order becomes PAID. Card refunds go back to the card through PayWay's Refund
API (KHQR refunds stay "returned by hand").

Already done (on `main`): Phases 1–8, Storefront and the payment polish (#53: only the gateway may mark a payment
paid). Same workflow as `task/task5.md`. This phase can run before or after Phase 9 (RabbitMQ): confirmation
stays in-process here, like KHQR.

Read first: `CLAUDE.md` (**Stock and money flows**: "payment processing is idempotent"), `task/task5.md`
(payment flow, `PaymentGateway`), `PRD.md` §3.7 Payments, and the PayWay docs:
- Purchase: https://developer.payway.com.kh/ecommerce-checkout/purchase
- Check transaction: https://developer.payway.com.kh/ecommerce-checkout/check-transaction
- Refund: https://developer.payway.com.kh/ecommerce-checkout/refund-api

**Before Step 0:** a **PayWay sandbox merchant account** (free, register on the PayWay developer site) →
`merchant_id`, API key (`public_key`) and the RSA public key for refunds. Production needs the real merchant
account; nothing in the code changes, only env vars. Until then everything runs against the **fake PayWay**.

**Whitelisting:** PayWay only accepts API calls from domains / IPs it has whitelisted — anything else gets
`6: wrong domain` (https://developer.payway.com.kh/api-endpoints). When registering, ask the PayWay
integration team to whitelist the server's domain / public IP (sandbox and, later, production separately).
Check Transaction and Refund calls from a laptop on localhost will likely be refused, so Agents A and B verify
the real HTTP clients with recorded fixtures (`MockRestServiceServer`) and the sandbox smoke test runs from the
whitelisted server.

**Not in this phase:** ABA Pay / ABA KHQR / WeChat / Alipay / Google Pay through PayWay (one more
`payment_option` each — later, if wanted; Bakong KHQR stays our QR), saved cards / "credentials on file",
recurring card charges for memberships (each purchase is still a one-time payment), pre-auth, partial refunds
(a refund is always the whole payment), KHR card charges (USD only), PCI scope beyond SAQ A (we never see or
store a card number, CVV or expiry — not even in logs or `payment_events`).

**PRD change:** `PRD.md` §1.2 lists "Real card payments" as a v1 non-goal. This phase removes that line
(lead, Step 0).

---

## How the work is split

| | Agent A — PayWay gateway | Agent B — Card refunds | Agent C — Frontend |
|---|---|---|---|
| Branch | `cards/agent-a-gateway` | `cards/agent-b-refunds` | `cards/agent-c-frontend` |
| Builds | `PayWayClient` (signing, check transaction, real + fake), `PayWayGateway`, card checkout form, pushback, simulate for cards | `PayWayClient.refund` (RSA `merchant_auth`), card refunds in `RefundService`, late card payments refunded through PayWay | Card option at checkout and membership, hand-off to PayWay, return / cancel pages, admin labels, en + km |

**Step 0** (lead, on `main`) adds the method, provider, columns, config and contracts below, so no agent waits
for another.

---

## Permissions

Unchanged from Phase 5, plus:

| Feature | ADMIN | MANAGER | STAFF | CUSTOMER |
|---|---|---|---|---|
| Card checkout form for my order / plan | — | — | — | ✅ own only, while PENDING and not expired |
| Refund a card order (money goes back to the card) | ✅ | ✅ | ❌ | ❌ |
| Refund a late card payment through PayWay | ✅ | ✅ | ❌ | ❌ |
| PayWay pushback | no JWT; trusted only after Check Transaction | | | |

---

## Card payment flow

```
checkout (CARD) ─► Payment PENDING, provider ABA_PAYWAY, provider_ref = tran_id (= order no / SUB-…)
                   no network call (same rule as KHQR)
                         │
 customer clicks "Pay by card"
   GET /api/orders/{publicId}/payment/card-checkout ─► signed form fields (fresh req_time, hash)
   browser auto-submits the form to PayWay ─► customer enters the card on PayWay's page
                         │
   confirmation sources: ├─ pushback: PayWay POSTs to return_url = /api/payments/webhook/aba-payway
                         │    → only the tran_id is read; PayWayGateway asks Check Transaction (never trusts the body)
                         ├─ PaymentCheckJob (existing, provider-agnostic) → checkStatus(tran_id)
                         └─ dev/demo, fake PayWay only: POST /api/payments/{publicId}/simulate
                         ▼
   PaymentProcessor.confirm(...) — unchanged: APPLIED / DUPLICATE / LATE / AMOUNT_MISMATCH / …
                         ▼
   browser lands on continue_success_url = /orders/{publicId}/payment?card=done → polls the payment status
   cancel_url = /orders/{publicId}/payment?card=cancelled → "Payment cancelled, try again or pay by KHQR"

Refund (admin), CARD: PAID / PROCESSING / DELIVERED → PayWay Refund API (whole amount) → payment REFUNDED,
                       refund_ref stored. PayWay says no (e.g. > 30 days) → 409, nothing changes; the admin can
                       still "mark refunded by hand" after returning the money another way.
```

Why the pushback body is never trusted: it isn't signed with a secret we can check the way the KHQR relay is.
Reading only `tran_id` and asking PayWay ourselves makes a forged pushback harmless (worst case: one extra
Check Transaction call).

---

## Step 0 — shared contract (lead, on `main`)

Every agent builds on these files and **must not change them**.

### 1. `V13__card_payments.sql`
- `orders.chk_orders_payment_method` and `payments.chk_payments_method`: add `'CARD'`.
- `payments.chk_payments_provider`: add `'ABA_PAYWAY'`.
- `payments`: `refund_ref VARCHAR(100)` NULL (PayWay's refund reference), `card_brand VARCHAR(20)` NULL and
  `card_last4 VARCHAR(4)` NULL (shown to admins and the customer; from Check Transaction — **never** more than the
  last 4 digits).

### 2. Enums and checkout rules
- `PaymentMethod` (order **and** payment copies, frontend `PaymentMethod` type): `KHQR, CARD, CASH_ON_DELIVERY`.
- `PaymentProvider`: `BAKONG_KHQR, ABA_PAYWAY`.
- `DeliveryQuoteService`: CARD allowed for CITY and PROVINCE (prepaid, like KHQR); COD stays CITY-only. Error
  messages: "must be KHQR, CARD or CASH_ON_DELIVERY".
- `RefundService.target`: PAID / PROCESSING are refundable for KHQR **and CARD** (only COD is refused).
- `PaymentService.chargesKhr()` applies to `BAKONG_KHQR` only (cards are always USD).
- `PaymentService.createForSubscription(..., method)` takes the method ("KHQR" or "CARD"); the subscription
  module passes the buyer's choice (`BuyPlanRequest.paymentMethod`, default KHQR so old clients keep working).
- `app.payment.card.enabled` (default **false**): when false, CARD is rejected at checkout / buying a plan with
  a 422 ("Card payments are not available") and the storefront hides the option (`GET /api/shop/config` gains
  `cardPaymentsEnabled`).

### 3. Gateway contract additions
```java
public interface PaymentGateway {
    ...                                                           // unchanged
    /** Whole-payment refund at the provider. Not supported (KHQR) → UnsupportedOperationException. */
    GatewayRefund refund(GatewayRefundRequest request);           // providerRef, transactionRef, amount, currency
}
record GatewayRefund(boolean accepted, String refundRef, String message, Map<String, Object> raw) {}
```
- `BakongKhqrGateway.refund` throws `UnsupportedOperationException` (KHQR refunds stay by hand).
- `GatewayPayment` gains `cardBrand`, `cardLast4` (nullable; Bakong leaves them null). `PaymentProcessor` stores
  them on APPLIED / LATE — the only processor change, done by the lead.
- **`PayWayGateway`** (Step 0, thin): `provider()` = ABA_PAYWAY, `supports("CARD")`; `createCharge` returns
  `GatewayCharge(providerRef = request.reference(), null, null)` (no network); `checkStatus` →
  `PayWayClient.checkTransaction` (Agent A); `parseCallback` → `PayWayPushbackParser` (Agent A); `refund` →
  `PayWayClient.refund` (Agent B).
- `PayWayClient` interface: `checkTransaction(tranId)` → `Optional<GatewayPayment>`,
  `refund(GatewayRefundRequest)` → `GatewayRefund`. Step 0 ships **`FakePayWayClient`**
  (`app.payment.payway.mode=fake`, default in dev and tests): `markPaid(tranId, amount, brand, last4)`,
  `markDeclined(tranId)`, `failNextRefund(message)`; refunds of paid tran_ids succeed with `FAKE-RF-…`.
- **`CardCheckoutService.form(me, orderOrPaymentPublicId)`** → `CardCheckoutForm(actionUrl, Map<String,String>
  fields)` — Agent A. Step 0 version: 501.

### 4. Config (`app.payment.payway.*`)
`mode` (`fake` | `payway`), `base-url` (sandbox `https://checkout-sandbox.payway.com.kh`, must be https —
same check as Bakong), `merchant-id` (`PAYWAY_MERCHANT_ID`), `api-key` (`PAYWAY_API_KEY`), `rsa-public-key`
(`PAYWAY_RSA_PUBLIC_KEY`, PEM), `public-url` (`APP_PUBLIC_URL`, for `return_url`), `storefront-url`
(`STOREFRONT_URL`, for `continue_success_url` / `cancel_url`). Startup guard (like #53): `mode=payway` with
`app.payment.simulate.enabled=true` → the app refuses to start; `card.enabled=true` with `mode=payway` and a
blank merchant id / api key → refuses to start. Surefire pins `mode=fake`, no keys.

### 5. Test support
`PaymentFixtures.cardOrder(Map<Product, qty>)` (PENDING_PAYMENT CARD order), `payAtPayWay(order)` (fake says
APPROVED, Visa •••• 4242), `CardStep0SchemaTest` (constraints accept CARD / ABA_PAYWAY; checkout with CARD
creates the payment with `provider_ref` = order no and no QR).

---

## File ownership

| File / area | Owner |
|---|---|
| Step 0 files (migration, enums, `PaymentGateway` additions, `PayWayGateway`, `PayWayClient` interface, `FakePayWayClient`, `PaymentProcessor` card fields, `PaymentService` / subscription method param, `DeliveryQuoteService`, `RefundService.target`, config + guards, fixtures, `PRD.md`) | **lead only** |
| `PayWaySigner` (HMAC-SHA512 → Base64, field order per endpoint), `PayWayHttpClient.checkTransaction`, `PayWayPushbackParser`, `CardCheckoutService` + `GET …/payment/card-checkout` (orders and subscriptions), card branch of `PaymentSimulationService` | Agent A |
| `PayWayHttpClient.refund` (RSA `merchant_auth`), `PaymentSettlementService.refundForOrder` card path, `POST /api/admin/payments/{publicId}/refund-to-card` for late card payments, admin payment response `cardBrand` / `cardLast4` / `refundRef` | Agent B |
| Everything under `frontend/` (incl. `i18n/en.json` + `km.json`, `types/api.ts` beyond the Step 0 enum) | Agent C |
| `SecurityConfig`, `common/exception/**`, Flyway, `application*.yml` | **lead only** |

Agents A and B both edit `PayWayHttpClient`: Step 0 ships it as a shell (config, `RestClient`, both methods
throwing `UnsupportedOperationException`); A fills `checkTransaction`, B fills `refund`. Merge **A → B**, B
resolves the conflict.

---

## Agent A — PayWay gateway

### Build
- **`PayWaySigner`**: `hash = Base64(HMAC-SHA512(api-key, concat(values in the documented order)))`; absent
  optional fields count as `""`. One method per endpoint (purchase, check transaction) so the order is written
  once. **Check the field order against the docs links above** and put the link in the Javadoc.
- **`PayWayHttpClient.checkTransaction(tranId)`** (`mode=payway`): `POST …/api/payment-gateway/v1/payments/
  check-transaction-2` with `req_time` (UTC `yyyyMMddHHmmss`), `merchant_id`, `tran_id`, `hash`; short
  timeouts; Spring `RestClient`. Approved → `GatewayPayment(transactionRef = PayWay's apv / transaction id,
  amount, currency, paidAt, raw, cardBrand, cardLast4)`; pending / declined / not found / network error →
  empty, never an exception. **Verify the response field names and status values in the sandbox** and record
  a real (masked) response as a test fixture.
- **`CardCheckoutService.form`** (customer, own order or subscription; payment must be CARD, PENDING, not
  expired → else 404 / 409): fields `req_time`, `merchant_id`, `tran_id` (= `provider_ref`, ≤ 20 chars),
  `amount` (2 decimals), `currency` USD, `payment_option=cards`, `firstname` / `lastname` / `email` / `phone`
  from the account, `return_url` (Base64 of `{public-url}/api/payments/webhook/aba-payway`),
  `continue_success_url`, `cancel_url`, `lifetime` = minutes until `expires_at` (min 3), `hash`. Action URL
  `{base-url}/api/payment-gateway/v1/payments/purchase`. In `mode=fake` the action URL is null and the
  frontend shows the "simulate" button instead.
  **Sandbox check:** what PayWay does when the same `tran_id` is posted twice (customer cancelled, then tries
  again). If it refuses, Step 0's `provider_ref` must become `{reference}-{n}`: tell the lead before coding
  around it.
- **`PayWayPushbackParser`**: accepts JSON or form-encoded bodies, reads only `tran_id`; unknown tran_id or no
  tran_id → empty. Then `PayWayGateway` calls `checkTransaction`; approved → `PaymentConfirmation(WEBHOOK,
  ABA_PAYWAY, tranId, …, signatureValid = true)` ("verified by lookup"); not approved → empty (200, nothing
  changes). The pushback body goes into `payment_events.payload` only after stripping anything card-like
  (keep `tran_id`, `status`, `apv`).
- **Simulate** (fake PayWay only): `markPaid` at `FakePayWayClient`, then `confirm(SIMULATED, …)` — same rules as
  KHQR (404 with the real PayWay).

### Tests (at least)
- `sign_purchase_matchesDocumentedExample` (the docs' sample values → its sample hash, if the docs give one;
  else a fixed vector computed by hand and noted)
- `cardCheckout_ownPendingOrder_signedFields`, `cardCheckout_otherCustomer_404`, `cardCheckout_expired_409`,
  `cardCheckout_khqrOrder_409`, `cardCheckout_lifetimeNeverBelow3`
- `pushback_approvedAtPayWay_orderPaidWithCardLast4`, `pushback_forgedBodyNotApproved_noChange`,
  `pushback_twice_duplicate`
- `checkJob_cardApproved_confirms`, `checkJob_payWayDown_noException`
- `checkTransaction_realResponseFixture_parsed` (`MockRestServiceServer`)
- `simulate_card_paid`, `simulate_realPayWay_404`

---

## Agent B — Card refunds

### Build
- **`PayWayHttpClient.refund`**: `merchant_auth` = Base64 of the RSA-encrypted (in chunks, PayWay's public key)
  JSON `{mc_id, tran_id, refund_amount}`; `hash = Base64(HMAC-SHA512(api-key, request_time + merchant_id +
  merchant_auth))`. Accepted → `GatewayRefund(true, refundRef, …)`; refused (not COMPLETED, > 30 days, refund
  not enabled on the outlet) → `accepted = false` with PayWay's message; network error → exception (the admin
  retries; nothing was saved). **Verify the request / response against the Refund docs and the sandbox.**
- **`PaymentSettlementService.refundForOrder`**, CARD payments: lock the payment, then
  `gateway.refund(...)` for the whole amount; accepted → REFUNDED + `refund_ref`; refused → 409
  `REFUND_REJECTED` with PayWay's message, nothing changes (the order transaction rolls back). KHQR: unchanged.
  The PayWay call is inside the refund transaction on purpose (row locked, so two admins can't refund twice);
  note in the Javadoc that a crash between PayWay's "yes" and our commit leaves a refund PayWay knows about and
  we don't — the admin payment detail shows `refund_ref` missing and the PayWay merchant portal is the source of
  truth.
- **Late card payments** (`refund_required`, CARD, SUCCESS): `POST /api/admin/payments/{publicId}/refund-to-card`
  (ADMIN/MANAGER, `reason`) → refund through PayWay → REFUNDED, `refund_required` false, audit row. The existing
  "mark refunded by hand" stays for KHQR and for cards PayWay refuses.
- Subscription cancellations that flag `refund_required` on a CARD payment use the same endpoint.
- Admin payment list / detail: `cardBrand`, `cardLast4`, `refundRef`.

### Tests (at least)
- `refund_paidCardOrder_refundedAtPayWayStockBack`, `refund_deliveredCardOrder_refundRefStored`
- `refund_payWayRefuses_409NothingChanged`, `refund_payWayDown_5xxNothingChanged`
- `refund_cardTwice_409CalledOnce`
- `refundToCard_latePayment_refundedAndCleared`, `refundToCard_khqrPayment_409`, `refundToCard_staff_403`
- `merchantAuth_decryptsWithTestKeyPair` (encrypt with a test public key, decrypt with its private key in the test)

---

## Agent C — Frontend

### Build
- **`PaymentMethodPicker`**: "Card (Visa, Mastercard, UnionPay, JCB)" when `cardPaymentsEnabled`, for CITY and
  PROVINCE. Hint: "You'll enter your card on ABA PayWay's secure page".
- **`OrderPaymentPage`** for CARD: "Pay by card" button → fetch `card-checkout` → build a hidden `<form
  method="post">` with the fields and submit it (full-page navigation; no iframe, no card fields of our own).
  Fake mode (action URL null): the existing "Simulate payment" button. Countdown to `expiresAt` as for KHQR.
- **Return pages**: `?card=done` → "Checking your payment…" polling `GET /api/orders/{publicId}/payment` every
  3 s (max 2 min), then PAID / "still processing, we'll notify you"; `?card=cancelled` → message + "Try again" and
  "Pay with KHQR instead" (only shows KHQR if the order still allows switching — otherwise just "Try again").
  Paid card orders show "Visa •••• 4242".
- **Membership**: buy a plan with KHQR or Card; same hand-off and return pages under the subscription.
- **Staff / admin**: method label CARD in order lists, filters (`filters.ts`), order info and payment detail
  (brand + last 4, refund ref); refund dialog text for card orders: "The money goes back to the customer's card
  (PayWay)"; "Refund to card" button on late card payments.
- **i18n**: `en.json` and `km.json` for every new string (Khmer reviewed by the user before merge).

### Tests (at least)
- `PaymentMethodPicker` shows Card for PROVINCE, hides it when disabled
- `OrderPaymentPage` card: submits a form to the action URL with every field; fake mode shows simulate
- return page `card=done` polls until PAID; `card=cancelled` offers retry
- `AdminOrderDetailPage` card refund dialog text; "Refund to card" on a late card payment

---

## Rules for every agent

Same as Task 5. In addition: **never log, store or return** a full card number, CVV, expiry, the PayWay API key
or the RSA key; `payment_events.payload` for PayWay keeps only whitelisted fields. Hashes and keys are compared /
built in one class each (`PayWaySigner`, `PayWayHttpClient`). Money is `BigDecimal` scale 2 and sent to PayWay
as a 2-decimal string. No `Co-Authored-By` lines. Don't touch Flyway — ask the lead. Before finishing:
`cd backend && ./mvnw test` (and `cd frontend && npm test` for C) passes.

## Merge order

1. Step 0 → `main`.
2. Agents work in parallel from that `main`.
3. Merge **A → B → C** (B's `PayWayHttpClient.refund` sits next to A's `checkTransaction`; C only needs the API).
4. After all three, one end-to-end test on `main` (fake PayWay): CARD checkout → card-checkout form is signed →
   pushback for an approved tran_id → order PAID, card last 4 stored, staff + customer notified → the same
   pushback again is a DUPLICATE → refund → PayWay refund called once, payment REFUNDED, stock back; second CARD
   order expires, then PayWay approves late → LATE → "refund to card" clears it; membership bought by card →
   period ACTIVE.
5. **Sandbox smoke test** (manual, `mode=payway`, sandbox keys, run on the **whitelisted server** so PayWay
   accepts our API calls and can reach `APP_PUBLIC_URL` for the pushback): pay one order with PayWay's test
   card, see it PAID through the pushback, refund it.

## Done when

- [ ] PayWay sandbox account and keys in `.env` (user)
- [ ] Server domain / IP whitelisted by PayWay for the sandbox (user)
- [ ] Step 0 merged
- [ ] Agent A merged
- [ ] Agent B merged
- [ ] Agent C merged
- [ ] End-to-end test passes; sandbox smoke test done
- [ ] `CLAUDE.md` "Current phase" updated; `PRD.md` non-goal removed
