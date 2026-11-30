# Task Storefront — the customer website + staff orders (3 agents in parallel)

Phases 1–8 built the backend, but the frontend is still the Phase 0 skeleton (a home page with product cards,
an empty login page and an empty admin page). This phase builds the screens a real shopper and the shop's staff
use, on top of the **existing API** — so a customer can buy on the website end to end:

> browse → product → cart → address (map pin) → checkout (quote, coupon, voucher, member delivery) →
> KHQR payment screen / cash on delivery → my order + tracking → points, rewards, vouchers, subscription;
> staff: orders → status → assign driver / tracking number → delivered.

It comes **before Phase 9** (RabbitMQ & jobs): Phase 9 changes how work happens behind the API, not the API, so
these screens keep working. Same workflow as `task/task8.md` (plan → Step 0 → agents in worktrees → check wave
→ finish).

Read first: `CLAUDE.md` (**Frontend** rules: TypeScript strict, TanStack Query, API calls only in `src/api/`,
features in `src/features/{feature}`, every text through i18n `en` + `km`, role-guarded `/admin`, no secrets),
`PRD.md` §3.1–3.10 (what each screen is for), §4 (mobile-first), and Swagger
(`http://localhost:8080/swagger-ui.html`) for the exact request / response of each endpoint.

**Not in this phase:** admin pages for products, categories, stock, suppliers, purchase orders, promotions,
rewards, point rules, plans, users, delivery companies, payments, audit logs (ADMIN / MANAGER keep using
Swagger — later "Admin UI" phase); image upload UI; the dashboard / reports (Phase 10); the chatbot (Phase 11);
reviews; Telegram; email. **No backend changes by agents** (see "Backend gaps").

---

## How the work is split

| | Agent A — Shop & checkout | Agent B — My account | Agent C — Staff orders |
|---|---|---|---|
| Branch | `storefront/agent-a-shop` | `storefront/agent-b-account` | `storefront/agent-c-staff` |
| Builds | product page, search & filters, cart, addresses with map pin, checkout with quote, place order → payment screen | my orders + detail + cancel, notifications, profile & password, points, rewards & redeem, my vouchers, membership (plans, buy, pay) | `/admin` for STAFF / MANAGER / ADMIN: orders list + filters, order detail, status, assign driver, tracking number, cancel, refund |
| Dev server | `npm run dev -- --port 5174` | `--port 5175` | `--port 5176` |

**Step 0** (lead, on `main`) builds everything the three share: real login / register / logout with token
refresh, the header, routes with placeholder pages for every agent, UI building blocks, the error helper, the
KHQR payment panel (A uses it for orders, B for subscriptions), test setup, and the one backend endpoint the
staff screens need. After Step 0 every agent only fills in its own pages.

---

## Who sees what

| Area | Route | Roles |
|---|---|---|
| Home, product page, search | `/`, `/products/:slug` | everyone |
| Log in, register | `/login`, `/register` | logged out |
| Cart, checkout, payment | `/cart`, `/checkout`, `/orders/:publicId/pay` | CUSTOMER |
| My account | `/account/*` (orders, notifications, profile, addresses, points, rewards, vouchers, membership) | CUSTOMER |
| Staff orders | `/admin/orders`, `/admin/orders/:publicId` | STAFF, MANAGER, ADMIN (refund: MANAGER, ADMIN — check Swagger) |

Logged-out visitors can browse and see the cart button; "Add to cart" sends them to `/login?next=…` and back.
A staff account logging in lands on `/admin/orders`; a customer on where they came from (or `/`). The UI guard is
convenience only: the backend's `@PreAuthorize` and ownership checks are the real protection.

---

## UI rules (every agent)

```
data          TanStack Query only (useQuery / useMutation); query keys from src/api/queryKeys.ts;
              after a mutation invalidate what changed (cart, quote, order, points, …). No fetch in useEffect.
api           one file per area in src/api/ (catalog, cart, addresses, checkout, orders, account, loyalty,
              subscriptions, notifications, adminOrders); typed request / response; types in src/types/
money         shown with formatUsd (lib/money.ts); the browser NEVER calculates a price, discount or total —
              always show what the quote / order returned (CLAUDE.md: recalculate on the backend only)
errors        every failed request shows the backend's message (lib/apiError.ts → ErrorResponse.message);
              form field errors from ErrorResponse.details next to the field; 401 → refresh once → login
states        every screen has loading, error (with retry), and empty states
text          every visible string through t(); add keys to both en.json and km.json (Khmer translations
              may be simple, but never left in English)
names         product / category names in Khmer when the UI is Khmer (lib/localized.ts)
mobile first  usable at 375 px wide; tables become cards on small screens
a11y          real <button>/<a>/<label>, visible focus, alt text, aria-live for payment status
ids           URLs and API calls use publicId / slug only, never internal ids
```

---

## Step 0 — shared foundation (lead, on `main`) — done

Every agent builds on these files and **must not change them** (except adding keys to the i18n files and
adding query keys — append only, in your own section). If one of them blocks you, say so in the PR.

### What Step 0 gives you (use these, don't rebuild them)

| Need | Use |
|---|---|
| current user, login state | `useAuthState()` from `lib/auth.ts` (`status`: loading / authenticated / anonymous, `user`: `Me`); `useAuth()` from `hooks/useAuth.ts` adds `login`, `register`, `logout` |
| API calls | `api` from `api/client.ts` (adds the token; on 401 one shared `POST /auth/refresh`, retry once; refresh fails → logged out, guards send to `/login?next=`) |
| query keys | `queryKeys` in `api/queryKeys.ts` (`cart`, `unreadCount`, `notifications`, `me`, `orderPayment(id)`, …) — after a mutation invalidate e.g. `queryKeys.cart` so the header count updates |
| errors | `parseApiError(error)` → `{ status, code, message, fieldErrors }`, `apiErrorMessage(error, fallback)` in `lib/apiError.ts`; `<ErrorState error onRetry>` for failed queries |
| UI | `components/ui` (`import { Button, Field, Input, … } from '@/components/ui'`): Button (`loading`), Input / Select / Textarea, Field (label + error + hint, wires aria), Label, Card, Badge, StatusBadge (`kind` order / payment / subscription), Money, Dialog, ConfirmDialog (`pending`, `tone="danger"`), Spinner, LoadingState, EmptyState, ErrorState, Pagination (0-based), `useToast()` |
| KHQR | `<KhqrPaymentPanel payment refetch onPaid?>` in `components/payment/` (QR, amount, countdown, polls `refetch` every 3 s while PENDING, stops on SUCCESS / closed / expired, dev-only "Simulate payment"); `fetchOrderPayment(orderId)` in `api/payments.ts` |
| guards | `RequireRole` (roles optional = any logged-in user) and `GuestOnly` in `components/RequireRole.tsx`; routes in `app/router.tsx` are already guarded |
| redirects | `safeNext(next)` in `lib/safeRedirect.ts` (only in-app paths) |
| language | `setLanguage('en' \| 'km')` from `i18n/index.ts`; `localizedName(item, i18n.language)` |
| tests | `renderWithProviders(ui, { route })` and `signInAs(role)` in `src/test/render.tsx`; mock API modules with `vi.mock('@/api/…')` |

Placeholder pages (`PlaceholderPage`, "being built (agent X)") are where you start: replace the whole file,
keep the exported component name (the router imports it). `features/profile/components/AccountLayout.tsx` is a
bare `<Outlet />` for Agent B to turn into the account navigation. `api/cart.ts` (`fetchCart`) and
`api/notifications.ts` (`fetchUnreadCount`) were started by Step 0 for the header: A and B add to them, without
changing those two functions.

i18n: `en.json` / `km.json` have empty top-level `shop`, `account`, `staff` objects; put your keys inside yours.
Shared texts already exist: `common.*` (loading, retry, cancel, confirm, previous / next, …), `status.*`
(every order / payment / subscription status), `payment.*`, `nav.*`.

### Backend: `GET /api/admin/drivers` (STAFF, MANAGER, ADMIN)
Active STAFF users with position "Driver", by name: `[{ publicId, fullName, phone, ordersOutForDelivery }]`
(not paginated — a short list). Assign one with `PUT /api/admin/orders/{id}/driver { driverPublicId }`.

### Dev setup
- One backend + database for everyone (lead keeps it running from `main`): `localhost:8080`, Postgres on
  `localhost:5434`, test accounts in `~/Documents/Java/psar-skeleton/dev-accounts.md` (admin, manager, staff,
  driver, customer), seed products (2 categories, 5 products). Agents may create their own customers
  (register) and test data through the API, but never delete or edit others'.
- Each agent's Vite on its own port (table above) proxies `/api` to `localhost:8080`.

---

## File ownership

| File / area | Owner |
|---|---|
| Step 0 files (`lib/*`, `hooks/*`, `api/{client,auth,payments,queryKeys}.ts` existing parts, `app/router.tsx`, `components/**` incl. layouts, `ui`, `payment`, guards; `features/auth/**`, `src/test/**`, `vite.config.ts`, `package.json` deps added in Step 0) | **lead only** |
| `features/catalog/**` (except HomePage's card grid from Step 0 — A may extend it with search), `features/cart/**`, `features/checkout/**`, `features/profile/components/Address*` + `pages/AddressesPage`, `api/{catalog,cart,addresses,checkout,deliveryCompanies}.ts` | Agent A |
| `features/orders/**`, `features/profile/**` (except addresses), `features/loyalty/**`, `features/subscription/**`, `features/notifications/**`, `api/{orders,account,loyalty,subscriptions,notifications}.ts` | Agent B |
| `features/admin/**`, `api/adminOrders.ts` (+ `api/drivers.ts`) | Agent C |
| `en.json` / `km.json`, `queryKeys.ts` | everyone, **append only** in your own top-level section (`shop.*` A, `account.*` B, `staff.*` C) |
| `backend/**`, `.github/**` | **lead only** |

New npm dependencies: A may add `leaflet` + `react-leaflet` (+ types). Anything else → ask the lead in the PR.

---

## Agent A — Shop & checkout

### Build
- **Product page** `/products/:slug`: images (or the placeholder), Khmer / English name, price per unit, in
  stock or not, description, breadcrumb, quantity stepper, "Add to cart" (`POST /api/cart/items`; logged out →
  login and back). Home: search (`?q=`), sort, in-stock filter, pagination; cards link to the product page.
- **Cart** `/cart`: lines with image, name, unit price, quantity (`PUT`, `DELETE`), line total and subtotal as
  the API returns them, "unavailable" lines explained, clear cart, empty state; header count updates.
- **Addresses** `/account/addresses` (+ inline in checkout): list, add, edit, delete, set default. CITY: Leaflet
  + OpenStreetMap map, drag the pin / "use my location", pin must be in Phnom Penh (backend 422 shown), house no,
  street, landmark. PROVINCE: province list, delivery company (`GET /api/delivery-companies`), branch name;
  KHQR only (explained).
- **Checkout** `/checkout`: pick address, payment method (COD only for CITY), coupon field, voucher field
  (`?voucherCode=`), note → `GET /api/checkout/quote` on every change; show lines, product discounts, order
  discount, reward discount, delivery fee (and "free member delivery — you saved $x" from the `member`
  section), total, and the coupon / voucher reasons when they don't apply. "Place order" (`POST /api/checkout`,
  disabled while placing — a double click must not place two orders) → KHQR: `/orders/:publicId/pay`
  (KhqrPaymentPanel with the order's payment, then "View order"); COD: confirmation → order page. 409 / 422
  (stock gone, coupon used up, voucher used) → the message, the quote refreshed.

### Tests (at least)
- add to cart while logged out → login → back on the product with the item added (component test with mocked API)
- checkout shows the quote's numbers exactly (no client maths); place order button disabled while pending
- CITY address form requires a pin; PROVINCE requires a company; COD hidden for PROVINCE
- manual run (in the PR): customer buys 2 products by KHQR (simulate) and 1 by COD; coupon + voucher; a
  PROVINCE order; Khmer UI; 375 px wide

---

## Agent B — My account

### Build
- **Account area** `/account`: side / top nav for the pages below; dashboard with name, points balance,
  membership status, latest order.
- **My orders** `/account/orders` (paginated, status filter) and **order detail** `/account/orders/:publicId`:
  items, money breakdown, promotions / voucher used, member order, delivery (address, company, tracking link),
  status timeline, payment status; "Pay now" while PENDING_PAYMENT (→ `/orders/:publicId/pay`); "Cancel" when
  the API allows it (confirm dialog, reason).
- **Notifications** `/account/notifications`: list (paginated), mark one / all read, bell count updates; a
  notification with a link opens it.
- **Profile** `/account/profile`: full name (EN / KH), gender, date of birth, phone, language (also switches the
  UI), Telegram chat id; **password** change (logs out other sessions — say so).
- **Points** `/account/points`: balance, expiring soon, history (paginated: earned, redeemed, expired,
  refunded, adjusted, with order number / reward name).
- **Rewards** `/account/rewards` (catalog from `GET /api/public/rewards`, also linked from the header): cost,
  stock, "Redeem" with confirm (409 not enough points / out of stock shown) → the new voucher code with "copy".
  **My vouchers** `/account/vouchers`: status tabs, code (copy), what it gives, expires, used on order.
- **Membership** `/account/membership`: current status (member until, plan, benefits), the pending purchase if
  any, plans (`GET /api/public/subscription-plans`, price per month), "Buy" → KHQR payment
  (KhqrPaymentPanel with the subscription's payment; polls the subscription until ACTIVE), cancel an unpaid
  purchase, history.

### Tests (at least)
- order detail: "Pay now" only for PENDING_PAYMENT, "Cancel" only when cancellable
- redeem: not enough points → the message, balance unchanged in the UI
- membership: buying while a purchase is pending shows it instead of a second QR
- manual run (in the PR): cancel an unpaid order; redeem a reward and use the code in checkout (A's page, or
  Swagger before A merges); buy Monthly and pay (simulate) → member; notifications appear; Khmer UI; 375 px

---

## Agent C — Staff orders

### Build
- **Admin layout** for STAFF / MANAGER / ADMIN: nav shows only what the role may use (this phase: Orders).
- **Orders** `/admin/orders`: paginated table (cards on small screens) — order no, customer, phone, delivery
  type, status, payment method / status, total, driver / tracking, created; filters: status, delivery type,
  payment method, date range, search by order no / phone (whatever `GET /api/admin/orders` supports — check
  Swagger); auto-refresh every 30 s.
- **Order detail** `/admin/orders/:publicId`: everything the API returns (items, money, customer, address with a
  map link, timeline, payment). Actions, each shown only when the order's status allows it and the backend
  confirms (409 / 422 → message): next status (`PATCH …/status`), assign driver for CITY (driver list from
  `GET /api/admin/drivers`), tracking number for PROVINCE (`PUT …/tracking`), cancel with reason, refund with
  reason + restock (MANAGER / ADMIN only, confirm dialog). The history timeline refreshes after each action.

### Tests (at least)
- actions offered per status (e.g. PAID CITY → assign driver; HANDED_TO_COURIER needs a tracking number)
- refund hidden for STAFF
- manual run (in the PR): staff takes a COD CITY order from CONFIRMED to DELIVERED (assigning the driver) and a
  PROVINCE KHQR order to HANDED_TO_COURIER with a tracking number; manager refunds one; the customer sees each
  change (B's order page or Swagger)

---

## Backend gaps

Agents **do not change the backend**. If a screen needs something the API doesn't give (a missing field, a
filter, a confusing error, a bug), write it in the PR's "Backend gaps" section with the endpoint and an
example, and work around it if you can. The lead fixes them in one backend PR before the finish step.

### Gaps the agents reported (storefront/backend-gaps)
Fixed: dev proxy drops `Origin` (agents' ports 5174–5176 got 403 on writes); customer notification links are
storefront paths (`/account/orders/{id}`, `/account/membership`, `/account/points`; promotions → `/`);
`OrderDetailResponse.cancellable` / `payable`; `PUT /api/me/password` returns a new token pair (other devices
logged out, this one stays); `GET /api/admin/orders?paymentMethod=`; staff can't cancel a paid order (409, refund
instead); `nameKh` on cart and quote lines; Swagger `CheckoutLine` / `CheckoutQuoteLine`; tracking URL placeholder
documented as `{tracking_no}`.
Later: reward / voucher names in Khmer (needs a `name_kh` column + admin UI → Admin UI phase); address
`@AssertTrue` errors keyed by method name (frontend maps them); delivery companies' internal `id` (known).

## Rules for every agent

Follow `CLAUDE.md` and the **UI rules** above. TypeScript strict, no `any`. Components small; pages in
`pages/`, pieces in `components/`. Before finishing: `cd frontend && npm run build && npm run lint && npm test`
pass, and the manual run in your section is done in a real browser against the shared backend (list what you
did in the PR, with a screenshot or two). No `Co-Authored-By` lines.

## Merge order

1. Step 0 → `main` (includes `storefront/home-products`).
2. Agents work in parallel from that `main`.
3. Merge **A → B → C** (B's "Pay now" and C's manual runs are easier with A's checkout). After each merge, the
   next branch merges `main` in and re-runs build / lint / test.
4. Backend gaps PR (lead), if any.
5. Finish: one walkthrough on `main` in the browser — a new customer registers, adds an address with a pin, buys
   by KHQR with a coupon (simulate), and by COD; staff delivers both; the customer sees points, redeems a
   reward, uses the voucher, buys Monthly and gets free delivery on the next order; all in Khmer once; at
   375 px once. `CLAUDE.md` "Current phase" updated; worktrees removed.

## Done when

- [x] Step 0 merged
- [x] Agent A merged
- [x] Agent B merged
- [x] Agent C merged
- [x] Backend gaps fixed (or none)
- [x] Walkthrough passes; `CLAUDE.md` "Current phase" → Storefront done, next Phase 9

### Walkthrough (2026-11-30, on `main` after #38)
New customer registered → Jasmine Rice ×9 → checkout with an inline CITY address (map pin) → coupon `AGENTA10`
−$10.80 → KHQR ORD-000015 $98.20, paid by simulate. Khmer UI at 375 px: Red Rice → cash on delivery ORD-000016
$6.50 (summary in Khmer, no horizontal scroll). Staff UI: ORD-000016 Confirmed → Preparing → driver from
`/api/admin/drivers` → Out for delivery → Delivered (payment Paid); ORD-000015 the same through the staff API.
Customer: points history "Earned +1" for ORD-000015 (+100 admin adjustment to reach the only reward) → redeemed
the 100-point reward → voucher → bought Monthly by KHQR (simulate) → member until 30 Dec 2026 → next order Red
Rice ×2 with the voucher: −$2.00, delivery "Free (member) — you saved $1.00", ORD-000017 $9.00 paid, marked
member order.

