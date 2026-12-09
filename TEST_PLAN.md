# ShopStream Test Plan

## 1. Purpose and source

This plan defines how to verify the ShopStream requirements in [ShopStream_PRD.html](./ShopStream_PRD.html), version 1.1. It covers the required storefront and ordering journey, API behavior, semantic-search quality, reliability, and the optional assistant separately.

The PRD is the source of product acceptance criteria. The current implementation also has documented behavior that should be regression-tested, including a 0.64 cosine-similarity floor, five catalog categories, separate Commerce and Discovery services, and an idempotency key on order placement. These implementation-specific checks are identified below and must not be mistaken for original PRD requirements.

## 2. Objectives

- Verify product and order APIs return correct, validated data.
- Verify natural-language search ranks relevant products and clearly identifies keyword fallback.
- Verify related products are useful, meet the response contract, and navigate to product details.
- Verify cart and checkout preserve the intended journey without trusting client-submitted prices.
- Prove order creation and stock decrement are atomic, including concurrent purchases.
- Verify customers can retrieve their own order details and history.
- Verify the storefront handles loading, empty, degraded, and error states clearly.
- Verify optional/bonus capabilities do not become blockers for the required release.

## 3. Scope

### Required release scope

- Product catalog listing, pagination, category/keyword filters, and product details.
- Semantic product search using product names, descriptions, and tags.
- Keyword fallback when embeddings are unavailable, with a visible fallback indicator.
- At least one related-products strategy; current implementation uses `SIMILAR`.
- Cart add/update/remove and checkout-lite with customer email.
- Backend-calculated subtotal, order-time price snapshots, and atomic inventory decrement.
- Individual order retrieval and customer order-history API.
- Search-to-product-to-related-item-to-cart-to-checkout-to-confirmation-to-lookup journey.
- Loading, validation, empty, and error handling.

### Conditional or bonus scope

- AI shopping assistant (FR-08): test only if it is implemented or enabled for a release. It is not a required MVP gate.
- Hybrid search, advanced visual polish, and a dedicated order-history screen are optional.
- Idempotency is optional in the PRD but is part of the current Commerce API contract; test it as a regression requirement for this implementation.

### Explicitly excluded

- Payment gateway, shipping-carrier integration, tax calculation, admin merchandising, password-based customer authentication, and production commerce infrastructure.
- Do not create tests that assume sign-in, payment authorization, shipment tracking, or a server-persisted cart.
- Email-only order lookup is an assessment shortcut, not production-grade identity verification.

## 4. Product and test-data notes

- The PRD's original seed set has six products. The demo has since expanded to 24 products across ELECTRONICS, APPAREL, HOME, DRINKWARE, BEVERAGES, and BEAUTY. Tests must retain the PRD's original benchmark products and tolerate the expanded catalog; do not assert that the catalog has only six products or three categories.
- Use a disposable test database and deterministic product fixtures for inventory, invalid-product, and concurrency cases. Do not run destructive stock tests against a shared or valuable database.
- Reserve a product with stock `1` for the last-unit concurrency test and products with enough stock for normal checkout tests.
- Use unique test emails and idempotency keys per test. Do not use real customer email addresses.
- The browser acceptance suite places real demo orders and consumes stock. Run it against a disposable/local demo stack with known stock.
- Search benchmark queries from the PRD:
  1. `wireless listening for commuting` → Wireless Earbuds Pro in top three.
  2. `gift for someone who runs` → Running Shorts or Hoodie in top three.
  3. `morning coffee ritual` → Ceramic Pour-Over Set in top three.
- Expanded-catalog regressions:
  - `something to drink` returns drinkable BEVERAGES, not drinkware.
  - `something to drink in` returns DRINKWARE, not beverages.
  - `perfume` returns BEAUTY/fragrance products.
  - `Toy Automobile` returns no weakly related result.
  - `Some apparel for a Party` must not return unrelated/non-apparel results.
- Current implementation uses cosine similarity with a 0.64 floor. Scores are similarity values, not probabilities. This is an implementation regression threshold, not a threshold specified by the PRD.

## 5. Test levels and approach

| Level | Focus | Main evidence |
|---|---|---|
| Unit | Validation, use-case rules, ranking/filtering, UI state transitions | Focused Java and frontend unit tests |
| Component/integration | Repository behavior, migrations, embedding adapter, HTTP clients, order transaction and stock | Spring tests with isolated PostgreSQL/provider stubs |
| Contract | Consumer requests and responses match provider-owned OpenAPI schemas | Contract acceptance tests through the gateway |
| End-to-end | Shopper journey across Discovery UI, Checkout UI, gateway, Discovery, Commerce, and databases | Playwright journey |
| Quality/evaluation | Search relevance against a fixed query set and expanded catalog | Real-model quality gate; record top-three IDs, scores, and mode |
| Resilience | Embedding outage/cold index, recovery, and checkout independence | Provider-outage acceptance and service health/metrics |
| Manual exploratory | Responsive layout, keyboard use, content clarity, and unusual query/cart flows | Checklist and recorded defects |

Use deterministic stubs for failure-path tests where possible. Keep a smaller real-model search evaluation for semantic behavior; do not replace it with a mock-only result.

## 6. Requirements traceability

| PRD requirement | Planned coverage |
|---|---|
| FR-01 Product Catalog | CAT-01 to CAT-04 |
| FR-02 Semantic Product Search | SRCH-01 to SRCH-07 |
| FR-03 Related Product Discovery | REL-01 to REL-04 |
| FR-04 Shopping Cart and Checkout | CART-01 to CART-05 |
| FR-05 Order Placement | ORD-01 to ORD-08 |
| FR-06 Order Retrieval | RET-01 to RET-04 |
| FR-07 Shopper Storefront UI | UI-01 to UI-06 |
| FR-08 Optional AI Shopping Assistant | AI-01 to AI-05, conditional |
| NFR: integrity, reliability, maintainability, configuration | NFR-01 to NFR-07 |

## 7. Detailed test cases

### 7.1 Catalog APIs and product details

| ID | Priority | Scenario and procedure | Expected result |
|---|---|---|---|
| CAT-01 | P0 | Call `GET /products` with default and explicit page/size values. Traverse all pages. | `200`; valid page metadata; no duplicate or missing products between pages; every product exposes ID, SKU, name, descriptions, category, price, stock, tags, and status. |
| CAT-02 | P0 | Request a page beyond the last page, then use invalid page/size values including size above the documented maximum. | Beyond-last page is a valid empty page; invalid parameters return the documented client error with a useful error body. |
| CAT-03 | P0 | Filter catalog by each available category, including categories in the expanded demo. | Only matching category products are returned; an unknown category produces an empty result or documented validation response, never unrelated items. |
| CAT-04 | P0 | Filter by a case-insensitive substring from a product name and by a tag; compare with unfiltered data. | Filter matches names/tags as documented; filtering does not alter authoritative prices or stock. |
| CAT-05 | P0 | Fetch a known product and a nonexistent ID via `GET /products/{id}`. | Known product includes current price/stock/status; unknown product returns a client-safe `404`. |
| CAT-06 | P1 | Inspect zero-stock/out-of-stock fixture products in listing/detail. | Status and stock are consistent; UI clearly identifies unavailable products and checkout cannot purchase them. |

### 7.2 Semantic search and fallback

| ID | Priority | Scenario and procedure | Expected result |
|---|---|---|---|
| SRCH-01 | P0 | Submit each of the three PRD benchmark queries to `POST /search/semantic`; record top three IDs and scores. | `searchMode=SEMANTIC`; the expected product appears in the top three for every benchmark query; scores are in descending order. |
| SRCH-02 | P0 | Run each benchmark query through literal catalog search and semantic search. Compare results and inspect whether the semantic ranking reflects intent rather than requiring exact phrase matches. | Semantic mode is reported; benchmark relevance passes. Literal search is used as a comparator, not as the semantic acceptance oracle. |
| SRCH-03 | P0 | Search expanded-catalog intents: drink, perfume, Toy Automobile, and party apparel. | Drink query returns beverage products only; perfume returns fragrance products; Toy Automobile returns no products; party-apparel query does not return unrelated categories or weakly related items. |
| SRCH-04 | P0 | Submit empty, whitespace-only, overlong, and otherwise invalid query/limit inputs. | Invalid inputs return the documented client error; no unhandled exception or success-shaped invalid response. Valid results include query, mode, and results. |
| SRCH-05 | P0 | Stop or stub the embedding provider as unavailable, then search a term also present in product names/tags. | Search remains available through keyword fallback; response says `KEYWORD_FALLBACK`; UI visibly labels fallback; no unhandled provider error is exposed to the shopper. |
| SRCH-06 | P0 | With the provider unavailable, complete a checkout independently of search. | Order placement remains available; checkout does not require the embedding provider. |
| SRCH-07 | P1 | Start with a cold/empty vector index while the catalog is available, then allow indexing/recovery to complete. | Keyword search remains available while the semantic index is unavailable; index readiness becomes healthy only after a complete usable index is active. |
| SRCH-08 | P1 | Change a product's descriptive text or model version in a test environment and exercise reindexing. | New index is built completely before activation; no mixed-model or partial index is served; failed rebuild leaves the prior valid index or keyword fallback usable. |
| SRCH-09 | P1 | For semantic results, verify score floor and explicit category-intent filtering (implementation regression). | No result below the currently documented 0.64 floor; explicit category intent excludes other categories. Treat changes to this threshold as an intentional, documented tuning decision. |
| SRCH-10 | P1 | Simulate a slow embedding response near the configured request deadline and repeat searches. | A response within the configured timeout remains semantic; an actual timeout degrades clearly and recovers after the documented cooldown. No result should be mislabeled as semantic after fallback. |

### 7.3 Related-product discovery

| ID | Priority | Scenario and procedure | Expected result |
|---|---|---|---|
| REL-01 | P0 | Call `GET /products/{id}/related?type=SIMILAR` for products in categories with sufficient peers. | Returns 3–6 unique products, excludes the source product, and provides name, price, and reason. |
| REL-02 | P0 | Open a product detail page with recommendations and select a recommendation. | Recommendation is clickable and opens the selected product detail page with the correct product ID/name. |
| REL-03 | P1 | Request recommendations for an unknown product and an unsupported strategy. | Unknown product returns documented `404`; unsupported type returns documented client error; no generic server error. |
| REL-04 | P1 | Check recommendation price and stock, then navigate to the recommended product. | Displayed product facts are current and agree with Commerce; stale recommendation metadata cannot authorize a purchase. |

### 7.4 Cart and checkout UI

| ID | Priority | Scenario and procedure | Expected result |
|---|---|---|---|
| CART-01 | P0 | Add a product from a detail or search result to the cart. | Cart shows the product, quantity, and price; badge/count updates; navigation to checkout app retains the session cart. |
| CART-02 | P0 | Increase and decrease quantity, then remove a line. | Cart state updates correctly; subtotal is recalculated; removing the last line produces an understandable empty-cart state. |
| CART-03 | P0 | Refresh the cart and navigate between the separate storefront apps in the same browser session. | The supported session cart contract remains readable across the route boundary and refresh; no server-side persistence is assumed. |
| CART-04 | P0 | Alter a client-side cart price or submit stale price data before checkout. | Client price is not authoritative; checkout/order uses current Commerce price and server-calculated subtotal. |
| CART-05 | P0 | Submit checkout with missing/malformed email, empty cart, or unavailable product. | Inline or API error is clear; no order is created and no stock is consumed. Valid email and cart proceed to confirmation. |

### 7.5 Order placement, inventory, and integrity

| ID | Priority | Scenario and procedure | Expected result |
|---|---|---|---|
| ORD-01 | P0 | Submit a valid one-line order with available stock. | `201`; human-readable order number, customer email, `PLACED` status, timestamp, line quantity, unit-price snapshot, and server-calculated subtotal are returned; stock decreases by quantity. |
| ORD-02 | P0 | Submit a valid multi-line order with enough stock for every line. | All lines and stock updates commit together; subtotal equals the sum of server-calculated line totals. |
| ORD-03 | P0 | Submit no lines, quantity 0, negative quantity, malformed email, unknown product, or an out-of-stock product. | Request is rejected with a meaningful client error; no order, partial line, or stock change occurs. |
| ORD-04 | P0 | Submit a cart where one line exceeds stock after another line is otherwise valid. | `409` with a clear insufficient-stock error; no order lines commit and no product stock changes. |
| ORD-05 | P0 | Submit two concurrent orders for a fixture with stock 1. | Exactly one order succeeds; the other receives a stock conflict; final stock is 0, never negative. |
| ORD-06 | P0 | Submit duplicate product lines in one request. | Quantities are aggregated consistently (current implementation contract); stock is decremented by the aggregate quantity exactly once. |
| ORD-07 | P0 | Change catalog price after placing an order, then retrieve the order. | Historical order line retains original product name and unit-price snapshot; current catalog price may differ. |
| ORD-08 | P1 | Repeat an identical order with the same idempotency key; then reuse the key with a different normalized cart. | Identical replay returns the original order without extra stock decrement; different cart returns an idempotency conflict and changes no stock. A failed request does not reserve stock or consume a reusable key. |
| ORD-09 | P1 | Submit malformed/missing idempotency key to the current API. | Request is rejected as specified by the current Commerce contract. This is an implementation contract regression; idempotency itself is optional in the PRD. |

### 7.6 Order retrieval and customer history

| ID | Priority | Scenario and procedure | Expected result |
|---|---|---|---|
| RET-01 | P0 | Retrieve a just-created order by order number and matching email. | Order detail includes number, status, subtotal, timestamp, product names, quantities, and historical unit prices. |
| RET-02 | P0 | Retrieve order history for an email with multiple orders and for an unknown email. | Matching orders are returned; unknown email returns an empty list; order content is not leaked across customer email scopes. |
| RET-03 | P0 | Retrieve an unknown order number and retrieve an existing order with a nonmatching email. | Safe not-found/unauthorized behavior consistent with the API contract; response does not disclose another customer's order details. |
| RET-04 | P1 | Use the order lookup UI with valid, missing, malformed, and mismatched lookup values. | Valid details/history render; errors and empty results are clear; no private order details appear for a mismatched email. |

### 7.7 End-to-end storefront journey

| ID | Priority | Scenario and procedure | Expected result |
|---|---|---|---|
| UI-01 | P0 | Search `gift for someone who runs`, open a result, select a related product, add it to cart, review subtotal, checkout with an email, record confirmation number, and look up the order. | Entire PRD primary journey succeeds across both frontend apps; selected products, quantities, totals, order, and retrieved order agree. |
| UI-02 | P0 | Deep-link directly to search, product detail, cart, checkout, order lookup, and order detail routes; refresh each page. | Route loads without relying on prior in-app navigation; app-owned route and static asset paths resolve correctly. |
| UI-03 | P0 | Exercise loading, empty search, semantic no-results, fallback, unavailable product, invalid checkout, server error, and order-not-found states. | Each state is understandable; no blank page, false success, stale result presented as current, or raw stack trace. |
| UI-04 | P1 | Use browser back/forward and navigate between Discovery and Checkout. | Navigation remains coherent and cart data is not lost within the supported session contract. |
| UI-05 | P1 | Navigate the core journey using keyboard only and inspect labels/focus order at desktop and narrow viewport widths. | Core controls are reachable and identifiable; content remains usable without horizontal clipping. The PRD does not define a formal accessibility or browser matrix; agree a formal standard before treating this as a compliance gate. |
| UI-06 | P1 | Simulate a lost order response and retry the same checkout submission. | With the current idempotency implementation, retry does not create a duplicate order or double-decrement stock; shopper can recover/display the original confirmation. |

### 7.8 Optional AI assistant (only if implemented)

| ID | Priority | Scenario and procedure | Expected result |
|---|---|---|---|
| AI-01 | Bonus | Ask assistant to find a product and compare suggestions with the existing search/detail APIs. | Assistant delegates to existing APIs and uses current catalog data; it does not maintain a second catalog. |
| AI-02 | Bonus | Ask for an unavailable product, fabricated ID, price, or stock level. | Assistant does not invent catalog facts; it explains that no supported item is available or retrieves current facts from Commerce. |
| AI-03 | Bonus | Build an order summary but do not confirm; attempt to induce submission through follow-up ambiguity. | No order is placed until the shopper explicitly confirms the current summary. |
| AI-04 | Bonus | Change product/quantity after confirmation, then attempt submission. | Previous confirmation is invalidated; a refreshed summary and explicit confirmation are required. |
| AI-05 | Bonus | Simulate LLM/tool/API failure and retry across distinct sessions. | Failure is handled gracefully; no accidental order is submitted; one session's pending order is not exposed to another. |

### 7.9 Non-functional and operational checks

| ID | Priority | Scenario and procedure | Expected result |
|---|---|---|---|
| NFR-01 | P0 | Verify embedding provider outage, search fallback, fallback metric, and successful checkout in one run. | Search degrades visibly and measurably; checkout remains independent of the provider. |
| NFR-02 | P0 | Inspect health/readiness endpoints and index readiness during startup, provider outage, and recovery. | Health signals distinguish service readiness from index/provider degradation; recovery is observable. |
| NFR-03 | P0 | Inspect logs, metrics, and traces while searching and checking out. | Trace context propagates; expected stock conflicts and keyword fallback are not misreported as server outages; no request body, free-text query, email, or order ID is used as a metric label. |
| NFR-04 | P0 | Search source/configuration for provider secrets and inspect runtime configuration. | Secrets are supplied through environment/configuration, not committed; no key appears in logs or client bundles. |
| NFR-05 | P1 | Call APIs from allowed development origins and an unapproved origin. | Development CORS behavior matches configured allowlist; unapproved origins are not granted access. |
| NFR-06 | P1 | Verify service code and tests respect ownership boundaries: Discovery reads Commerce HTTP, Commerce owns stock/order writes, and frontends use public APIs. | No direct cross-service database access or Discovery stock mutation; each provider contract remains independently testable. |
| NFR-07 | P1 | Measure representative route-load, search, product lookup, checkout, and recovery latency under the local demo workload. | Record results as a baseline. The PRD supplies no numeric latency/SLO target; do not claim a performance pass until an explicit target and workload are agreed. |

## 8. Execution order

1. **Pre-merge:** unit tests, isolated database/adapter tests, frontend tests, lint, build, and OpenAPI contract validation.
2. **Stack smoke:** start the local Compose stack; verify Commerce, Discovery, gateway, and both frontends are healthy; retrieve a product and run one semantic query.
3. **Required acceptance:** run catalog/API contract tests, the real-model semantic quality gate, and the Playwright shopper journey.
4. **Integrity/resilience:** run invalid order, multi-line rollback, last-unit concurrency, idempotency replay, provider outage, and recovery tests on disposable data.
5. **Manual release check:** walk through search → recommendation → cart → checkout → confirmation → lookup; inspect fallback and error states.
6. **Optional bonus:** run AI assistant cases only when that feature is included in the release candidate.

## 9. Environment and execution notes

- Local integration environment: Docker Compose with separate Commerce and Discovery databases, the same-origin gateway, both frontend apps, and the configured embedding provider.
- Service tests: Java 17+ and Maven; use isolated PostgreSQL integration tests where required.
- Browser acceptance: Node.js 22+, installed acceptance dependencies, and Playwright Chromium.
- Run the real-model quality check and browser acceptance only after the stack is ready and the model is available. The outage test must restore the provider in a `finally`/cleanup path.
- Use the repository README's test commands. In PowerShell, invoke `npm.cmd` if execution policy prevents running `npm.ps1`.
- Preserve acceptance output with query, mode, expected/observed top results, scores, product IDs, order ID (redacted where shared), and test run timestamp. Never record real customer data.

## 10. Entry and exit criteria

### Entry

- Candidate build and migrations complete successfully.
- Test environment uses disposable data and known stock.
- Health endpoints are ready; test accounts/emails and unique idempotency keys are prepared.
- Model/provider status is known before semantic evaluation begins.

### Exit / release gate

- All P0 cases pass; no open Critical/High defect affecting catalog correctness, search relevance, inventory integrity, order privacy, or the end-to-end journey.
- All three PRD benchmark queries meet top-three expectations in semantic mode.
- Provider outage demonstrably yields labeled keyword fallback and does not block checkout.
- Insufficient-stock and concurrent last-unit tests prove no partial commit and no negative inventory.
- Order prices/subtotals are server-authoritative and historical snapshots remain stable.
- Contract, frontend, build, and acceptance checks pass; any intentionally skipped optional case is recorded.
- P1 failures are triaged with an owner and explicit release decision. Bonus assistant cases are not a blocker unless the assistant is part of the candidate.

## 11. Defect severity and reporting

- **Critical:** negative/incorrect inventory, duplicate unintended order, cross-customer order disclosure, or corrupted order/price snapshots.
- **High:** a PRD benchmark query fails, semantic fallback is hidden, checkout is blocked by embedding outage, or the required journey cannot complete.
- **Medium:** a required API/UI state is incorrect but a safe workaround exists.
- **Low:** cosmetic issue or optional enhancement defect with no data, privacy, or core journey impact.

Every defect should include test ID, environment/build, steps, expected vs actual behavior, request/trace ID where safe, and sanitized evidence. Do not attach real emails, request bodies, secrets, or customer/order data.

## 12. Known PRD ambiguities to resolve before claiming broader conformance

- The PRD describes an initial six-item catalog, while the demo catalog was expanded to 20; acceptance should validate required products and behavior, not an outdated fixed count.
- The PRD requires relevant semantic top-three results but defines no quantitative relevance metric or universal minimum score. The current 0.64 absolute floor plus the 0.04 relative-score/lexical-support gate are implementation tunings; future changes should rerun the cross-category benchmark set and review false positives/false negatives.
- The PRD defines no latency, load, browser-support, or formal accessibility targets. This plan records baselines and basic exploratory checks, but formal pass/fail thresholds require product decisions.
- AI shopping assistant is explicitly optional. If developed, its explicit-confirmation and no-invented-product-data rules become release gates for that feature, not for the base storefront.
