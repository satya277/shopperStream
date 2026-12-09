# ShopStream End-to-End Test Cases

These are executable test specifications for the full ShopStream application, based on the [PRD](./ShopStream_PRD.html) and the coverage in [TEST_PLAN.md](./TEST_PLAN.md). They describe expected behavior across the two storefronts, gateway, Commerce, Discovery, databases, and embedding provider.

## Run conditions

- Run against a dedicated local/test Compose stack, never a shared or production database.
- Use unique `@example.test` emails and idempotency keys for every run.
- Reset or provision deterministic product stock before inventory and concurrency cases.
- The current demo catalog contains 24 products in six categories. Do not expect the historical six-item seed count.
- Semantic scores use cosine similarity; the current implementation's 0.64 floor is a documented regression setting, not a numeric requirement in the PRD.
- Cases marked **Conditional** require the optional capability or a specially provisioned test environment.
- Existing Playwright coverage is in `frontend/acceptance/tests/journey.spec.mjs`. This file is the test-case specification; it does not claim that every case below is automated.

## E2E-01 — Complete shopper purchase journey

**Priority:** P0  
**Plan links:** UI-01, SRCH-01, REL-01/02, CART-01/03, ORD-01, RET-01

**Preconditions**
- Commerce, Discovery, gateway, both storefronts, and semantic indexing are ready.
- Running Shorts or Hoodie and a related product have available stock.

**Steps**
1. Open the storefront and search for `gift for someone who runs`.
2. Verify the results are in semantic mode and Running Shorts or Hoodie appears in the top three.
3. Open one of the relevant products, then open a different product from its related-items strip.
4. Verify the related strip contains 3–6 unique products, excludes the current product, and shows a recommendation reason.
5. Add the related product to the cart. Open the cart and refresh the page.
6. Confirm the selected product and quantity remain in the session cart and the displayed price is current.
7. Continue to checkout, enter a unique valid email, and place the order.
8. Record the order number and verify the confirmation shows the order number, `PLACED` status, line item, and subtotal.
9. Open order lookup, enter the order number and same email, and retrieve the order.

**Expected**
- The full search → product → related product → cart → checkout → confirmation → lookup journey completes.
- Confirmation and lookup agree on order number, product, quantity, subtotal, and order-time unit price.
- Inventory is decremented by the purchased quantity exactly once.

## E2E-02 — PRD semantic search benchmark

**Priority:** P0  
**Plan links:** SRCH-01/02

**Preconditions**
- Semantic provider and current index are ready.

**Steps**
1. Search for `wireless listening for commuting`.
2. Search for `gift for someone who runs`.
3. Search for `morning coffee ritual`.
4. For each query, compare the top three semantic results with the literal catalog-search results.

**Expected**
- Each response reports `SEMANTIC`.
- Wireless Earbuds Pro appears in the first query's top three.
- Running Shorts or Hoodie appears in the second query's top three.
- Ceramic Pour-Over Set appears in the third query's top three.
- Semantic results are ordered by descending similarity and do not require exact phrase matches.

## E2E-03 — Beverage intent does not return drinkware

**Priority:** P0  
**Plan links:** SRCH-03

**Preconditions**
- Expanded catalog and semantic index are available.

**Steps**
1. Open the direct search link `/search?q=something+to+drink`.
2. Wait for results and inspect every displayed product card.
3. Open one beverage result and verify its product detail page.

**Expected**
- Search reports semantic mode and returns one or more drinkable products in the BEVERAGES category.
- No DRINKWARE product appears. The Ceramic Pour-Over Set is also excluded because it is brewing equipment, not a drink.
- The displayed result can be opened as a valid product detail page.

## E2E-04 — "Drink in" returns drinkware, not beverages

**Priority:** P0  
**Plan links:** SRCH-03

**Preconditions**
- Expanded drinkware catalog and semantic index are available.

**Steps**
1. Open `/search?q=something+to+drink+in`.
2. Inspect every result category, product name, and detail link.

**Expected**
- Semantic results are in the DRINKWARE category and include vessels such as cups, mugs, tumblers, or bottles.
- No BEVERAGES result (water, tea, kombucha, or juice) is shown.
- Each displayed result opens its own product detail page.

## E2E-05 — Unsupported intent returns a useful empty state

**Priority:** P0  
**Plan links:** SRCH-03, UI-03

**Steps**
1. Open `/search?q=Toy+Automobile`.
2. Wait for the search response.

**Expected**
- Search reports semantic mode and returns zero results for the current catalog.
- The UI displays the no-sufficiently-relevant-items message and a way to broaden the search or browse the catalog.
- No unrelated product is presented as a relevant match.

## E2E-06 — Product deep link, refresh, and related navigation

**Priority:** P0  
**Plan links:** REL-01/02, UI-02

**Steps**
1. Navigate directly to `/products/PRD-015`.
2. Verify product name, description, price, availability, and related-products section.
3. Refresh the page.
4. Select a related product and refresh its detail page.

**Expected**
- Direct navigation and refresh both render the correct product without first visiting the home page.
- Related-product links open the selected product.
- Product facts reflect Commerce's current catalog data.

## E2E-07 — Cart quantity, subtotal, removal, and cross-app persistence

**Priority:** P0  
**Plan links:** CART-01/02/03

**Preconditions**
- Choose an active product with stock of at least two.

**Steps**
1. Open its product page and add it to the cart.
2. Navigate to the cart, then refresh.
3. Increase quantity from one to two.
4. Verify the line quantity and subtotal.
5. Decrease quantity back to one and verify the subtotal again.
6. Remove the product.

**Expected**
- Cart contents survive the supported same-session navigation and refresh between the Discovery and Checkout apps.
- Quantity changes are reflected in the cart and subtotal using current product price.
- Remove leaves a clear empty-cart state; no order is submitted.

## E2E-08 — Checkout validation blocks malformed email

**Priority:** P0  
**Plan links:** CART-05, ORD-03

**Preconditions**
- Cart contains one available product.
- Observe or intercept `POST /api/orders`.

**Steps**
1. Proceed to checkout.
2. Enter a malformed email such as `not-an-email`.
3. Attempt to place the order.
4. Check the browser validation state and the order endpoint request count.

**Expected**
- The email field is invalid and checkout does not submit an order request.
- No confirmation appears, no order is created, and no stock is decremented.
- The shopper can correct the email and retry.

## E2E-09 — Stock changes during checkout

**Priority:** P0  
**Plan links:** ORD-03/04, NFR-01

**Preconditions**
- In a disposable environment, provision a product with stock `1`.
- Shopper A adds quantity `1` to cart and reaches checkout.
- Shopper B can place an order for the same final unit.

**Steps**
1. Shopper B purchases the final unit.
2. Shopper A submits the already-open checkout.
3. Inspect the error, cart state, order record, and product stock.

**Expected**
- Shopper A receives a clear insufficient-stock response (HTTP `409` at the API boundary).
- No order is created for Shopper A, no partial lines are committed, and the cart remains available for correction.
- Final stock is zero, never negative; Shopper A is not shown a success confirmation.

## E2E-10 — Lost order acknowledgement and safe retry

**Priority:** P1; current implementation regression  
**Plan links:** UI-06, ORD-08

**Preconditions**
- Cart contains an available item and checkout email is entered.
- A test proxy can allow the first `POST /orders` to commit and then drop its response.

**Steps**
1. Submit checkout and allow the server to commit the order while the browser loses the response.
2. Verify the UI presents an uncertainty/retry message, not a false confirmation.
3. Reload and retry with the same email/cart.
4. Compare the idempotency key and order number from both attempts.

**Expected**
- Retry uses the same idempotency key and returns the original order.
- Exactly one order exists and stock is decremented only once.
- The shopper eventually sees the original order confirmation.

## E2E-11 — Order lookup is scoped to the checkout email

**Priority:** P0  
**Plan links:** RET-01/03/04

**Preconditions**
- An order exists for a unique test email.

**Steps**
1. Look up the order with its correct number and matching email.
2. Repeat with the same order number and a different email.
3. Repeat with an unknown order number.

**Expected**
- Matching email retrieves the correct order details and historical prices.
- A mismatched email does not reveal the order; unknown references show a safe not-found/error state.
- No other customer's order number, items, or email is exposed.

## E2E-12 — Order history without an order number

**Priority:** P0  
**Plan links:** RET-02/04

**Preconditions**
- Create at least two orders for one test email and none for a second email.

**Steps**
1. Open order lookup, leave the order number blank, enter the first email, and submit.
2. Verify both orders appear and open one receipt.
3. Repeat with the second email.

**Expected**
- First email sees only its own order history and can open an order.
- Second email sees a clear empty-history message.
- No order is returned for another email.

## E2E-13 — Provider outage, visible fallback, and checkout availability

**Priority:** P0; run only on a disposable Compose stack  
**Plan links:** SRCH-05/06, NFR-01

**Preconditions**
- Semantic provider is running and the outage test can restore it in cleanup even on failure.
- A product with stock is available for checkout.

**Steps**
1. Record the current fallback metric.
2. Stop the embedding provider.
3. Search for a term with lexical catalog matches.
4. Verify the fallback indicator and search result list.
5. Verify the fallback metric increases.
6. Place a valid order while the provider remains unavailable.
7. Restore the provider in a `finally`/cleanup path.

**Expected**
- Search returns `KEYWORD_FALLBACK` and the storefront visibly labels the degraded mode.
- Fallback metric increases.
- Checkout succeeds independently of the embedding provider.
- Provider restoration completes and semantic readiness returns.

## E2E-14 — Search recovers after provider restoration

**Priority:** P1  
**Plan links:** SRCH-07/10, NFR-02

**Preconditions**
- Complete E2E-12 or simulate a provider timeout in an isolated environment.

**Steps**
1. Restore the provider and wait for its health/readiness signal.
2. Repeat a PRD benchmark search.
3. Inspect search mode and result ordering.

**Expected**
- Search returns to `SEMANTIC` after recovery.
- The benchmark expected product returns in the top three.
- No stale fallback state or incorrect semantic label remains.

## E2E-15 — Loading, API error, and retry state

**Priority:** P1  
**Plan links:** UI-03

**Preconditions**
- A browser route can be configured to delay/fail one read request and then allow a retry.

**Steps**
1. Open a product or search route while delaying its API response.
2. Verify the loading message.
3. Fail the request and verify a clear error state.
4. Use the retry control and allow the API request to succeed.

**Expected**
- Loading, failure, and recovered states are distinct and understandable.
- A failed request does not render stale/false product success or expose a stack trace.
- Retry loads the correct content.

## E2E-16 — Empty cart and deep-link recovery

**Priority:** P1  
**Plan links:** CART-02, UI-02/03

**Steps**
1. Open `/cart` in a fresh browser session.
2. Verify the empty-cart message and browse link.
3. Open `/orders/lookup` and refresh.
4. Open an order-detail deep link in a fresh session and enter the matching email when prompted.

**Expected**
- Empty cart is informative and links back to browsing.
- Lookup and order-detail routes load on direct navigation/refresh.
- Direct order-detail access requests email verification and reveals details only after the matching email is provided.

## Execution record

For each run, record the case ID, date/build, environment, result, sanitized evidence, and defect ID if applicable. Record expected and actual search mode/results for search cases. Never include real email addresses, secrets, request bodies, or customer data.
