# ShopStream Technical Documentation

This document describes the application as it is implemented in this repository. It is an engineering proof of concept (POC), not a claim of production readiness. The public HTTP contracts are maintained separately in the provider-owned OpenAPI files:

- [Commerce API](backend/commerce-service/openapi.yaml)
- [Discovery API](backend/discovery-service/openapi.yaml)
- [Version 1 browser cart schema](frontend/cart-v1.schema.json)

The [README](README.md) contains the shortest run and shopper walkthrough. [ADR.md](ADR.md) records the main architecture decisions and their trade-offs.

## 1. What the application is

ShopStream is a local online store demonstration with a 24-product seeded catalog. A shopper can browse or semantically search the catalog, inspect a product, view similar products, add an item to a browser-session cart, submit an order, and retrieve that order or email-scoped order history.

The architecture uses two independent backend services, two separately built frontend applications, and a same-origin gateway:

```mermaid
flowchart LR
  Browser --> Gateway
  Gateway --> DiscoveryApp
  Gateway --> CheckoutApp
  Gateway --> DiscoveryAPI
  Gateway --> CommerceAPI
  DiscoveryAPI --> CommerceAPI
  DiscoveryAPI --> Ollama
  DiscoveryAPI --> DiscoveryDB
  CommerceAPI --> CommerceDB
```

| Component | Responsibility | Local Compose address |
|---|---|---|
| Gateway | Same-origin page/API routing, browser telemetry counters, proxying | `http://localhost:8080` |
| Discovery app | Collection browse, search, product detail, similar-item links | Served behind the gateway |
| Checkout app | Cart, checkout, receipt, order detail/history lookup | Served behind the gateway |
| Commerce | Authoritative catalog, inventory, order placement and order history | `http://localhost:18081` |
| Discovery | Semantic and keyword search, recommendation retrieval and live catalog hydration | `http://localhost:18082` |
| Commerce PostgreSQL | Commerce-owned durable data | Internal Compose network |
| Discovery PostgreSQL + pgvector | Rebuildable derived search indexes | Internal Compose network |
| Ollama | Local embedding model provider | Internal Compose network |
| Jaeger | Optional local trace viewer | `http://localhost:16686` with telemetry profile |

Commerce and Discovery have separate databases and credentials. Discovery calls Commerce through HTTP; it does not read Commerce tables or write product, stock, or order data.

### AI/retrieval classification

ShopStream is **not a RAG agent**. Discovery uses a local embedding model to retrieve and rank catalog products, then returns product records for the browser to display. There is no generative model that turns retrieved products into a generated answer, and no autonomous agent or tool-calling loop. Intent/category filtering is deterministic application logic around vector and lexical retrieval.

## 2. Technology and repository layout

- **Backend:** Java 17, Spring Boot 3.5 (Commerce 3.5.8; Discovery 3.5.13), Spring MVC, validation, JDBC/JPA, Flyway, Micrometer, PostgreSQL 16. Discovery uses the PostgreSQL `pgvector` extension.
- **Embedding provider:** Ollama with `nomic-embed-text:v1.5` by default.
- **Frontend:** two React 18, TypeScript, Vite applications; React Router; Vitest and Testing Library.
- **Gateway:** small Node.js 22 HTTP proxy.
- **Acceptance:** Playwright tests against the running Compose stack.
- **Runtime:** Docker Compose v2; local named volumes hold databases and Ollama model files.

```text
backend/
  commerce-service/   Authoritative products, inventory and orders
  discovery-service/  Derived retrieval indexes and recommendation API
frontend/
  discovery-app/      Browse, semantic search and product detail
  checkout-app/       Cart, checkout and order lookup
  gateway/            Same-origin routing and browser event counters
  acceptance/         Playwright, live quality, and release checks
  cart-v1.schema.json Shared browser cart contract
compose.yaml          Local multi-service runtime
```

The services have their own Maven projects. The frontend apps have independent package manifests, builds, tests and Docker images. The apps communicate across their release boundary using ordinary same-origin navigation and the versioned session cart, not a shared runtime bundle.

## 3. Shopper journeys and route ownership

### Discovery app

The Discovery app owns:

| Browser route | Behavior |
|---|---|
| `/` | Browse the collection; filter by category; paginate |
| `/search?q=...` | Semantic results, fallback state, optional literal keyword comparison |
| `/products/{id}` | Product information, current stock/price, add-to-cart, similar products |
| `/discovery-assets/*` | Discovery app static assets |

The catalog filter exposes Electronics, Apparel, Home, Drinkware, Food & drink (the `BEVERAGES` category), and Fragrance (the `BEAUTY` category). Result cards show category, name, price and current availability.

The search page exposes whether a result used `SEMANTIC` or `KEYWORD_FALLBACK`. An empty semantic result is shown as “No sufficiently relevant items were found in this catalog”; it is not disguised as a provider outage. The optional keyword comparison is a separate, on-demand Commerce request and does not replace or delay semantic results. Commerce literal search checks name and tags, not descriptions.

Product detail renders catalog descriptions and tags, disables add-to-cart when unavailable, and shows up to six similar items when available. Similar results are navigable product links.

### Checkout app

The Checkout app owns:

| Browser route | Behavior |
|---|---|
| `/cart` | Refresh product facts, edit quantities, remove items |
| `/checkout` | Review current prices/stock and place an order |
| `/orders/lookup` | Look up one order or list history by email |
| `/orders/{orderNumber}` | Show an order received through navigation state, or prompt for email to retrieve it |
| `/checkout-assets/*` | Checkout app static assets |

Both apps support deep links and full-page navigation through the gateway. The two apps have accessible route-level loading/error states, retry controls for failed reads, and browser error-boundary messaging.

## 4. Browser cart and checkout recovery

The cart is stored in same-origin, same-tab `sessionStorage` under `shopstream.cart.v1`:

```json
{
  "version": 1,
  "lines": [
    { "productId": "PRD-023", "quantity": 1 }
  ]
}
```

Only product IDs and positive integer quantities cross this boundary. The cart does not store prices, availability, customer identity or order data. Readers validate the version and line format, aggregate duplicate product IDs, and writers project the allowed fields. An incompatible future format must use a new version/key and an explicit migration.

The Discovery app checks availability before adding an item. The Checkout app fetches each cart product from Commerce to refresh price, status and stock. It disables checkout when a line is unavailable or the requested quantity exceeds current stock. This browser-side check is for UX only; Commerce rechecks and reserves stock authoritatively inside the order transaction.

Before submitting, Checkout stores an exact pending order intent under `shopstream.checkout.intent.v1`. The intent contains an idempotency key and the normalized request body. This is deliberately separate from the cart: after an ambiguous timeout or lost acknowledgement, the client can safely retry the same intent even when the cart or current stock has changed. A definitive validation, missing-product or insufficient-stock response clears that pending intent; ambiguous transport/server failures do not assert that the order was rolled back.

When checkout succeeds, the app verifies that the response matches the pending customer and cart, clears the cart if it still represents that intent, and navigates to the receipt. The order number and email can then be used for a server-side lookup.

## 5. Commerce service

Commerce is the system of record for product details, prices, stock and orders. Its only runtime data dependency is its own PostgreSQL database.

### HTTP API

The gateway strips the `/api` prefix before forwarding these routes:

| Browser/API request | Purpose |
|---|---|
| `GET /api/products?page=0&size=20&q=&category=` | Paginated active catalog |
| `GET /api/products/{id}` | Current product detail |
| `POST /api/orders` | Place or replay an order; requires `Idempotency-Key` |
| `GET /api/orders?customerEmail=...` | List a customer's order history |
| `GET /api/orders/{orderNumber}?customerEmail=...` | Retrieve one order for its email |

The product page response includes `content`, zero-based `page`, `size`, `totalElements`, and `totalPages`. Each product includes ID, SKU, name, short and full descriptions, category, authoritative price, stock level, tags and status. Products with no stock remain visible and are reported as `OUT_OF_STOCK`; inactive products are not published in the catalog.

Product listing:

- Is ordered by product ID.
- Supports page sizes 1–100; defaults to page 0 and size 20.
- `q` is a case-insensitive literal substring filter over product name or tags; maximum length 200.
- `category` is a case-insensitive exact match; maximum length 64.
- Does not do semantic matching.

Order request:

```json
{
  "customerEmail": "shopper@example.test",
  "lines": [
    { "productId": "PRD-023", "quantity": 1 }
  ]
}
```

The request requires a valid email up to 254 characters, 1–100 lines, product IDs matching `[A-Za-z0-9._-]{1,64}`, and positive 32-bit quantities. Client prices are not accepted. A newly committed order returns `201`; an identical idempotent retry returns the original order with `200`.

### Order integrity and idempotency

Commerce canonicalizes the email by trimming and lowercasing it, aggregates duplicate product IDs, sorts product IDs, and computes a SHA-256 request fingerprint from the canonical email and quantities. A key must be 1–128 printable non-space ASCII characters.

Within one `READ COMMITTED` database transaction (15-second transaction timeout), Commerce:

1. Acquires a PostgreSQL transaction-scoped advisory lock derived from the idempotency key. This serializes first use across service replicas even though no order row exists yet.
2. Reads any committed order for the key. If the stored fingerprint matches, returns that exact order without changing stock. If it differs, returns `IDEMPOTENCY_CONFLICT`.
3. Locks product rows pessimistically in ascending product-ID order.
4. Rejects missing/inactive products or insufficient stock; otherwise decrements each stock row.
5. Snapshots each product name and unit price into order lines and calculates the subtotal from those prices.
6. Persists the order, unique idempotency key and fingerprint in the same transaction.

Any rejected/failed transaction rolls back its stock changes and does not consume an idempotency key. The stable lock order reduces deadlock risk; hot products can still serialize concurrent checkout. Order numbers use a PostgreSQL sequence beginning at `ORD-100001`; gaps are possible and numbering is not guaranteed to be gapless.

Order history and detail are looked up using normalized email. This is a POC convenience, **not authentication**. Responses are marked `no-store`.

### Commerce persistence and errors

Flyway migrations are append-only:

- `V1`: products, purchase orders, order lines, constraints and customer history index.
- `V2`: initial catalog products.
- `V3`: order-number sequence.
- `V4`: beverage and fragrance catalog expansion.
- `V5`: four drinkware products.

Key constraints include unique product SKU and idempotency key, nonnegative price/stock, positive order quantities, one line per product per order, and immutable name/price fields on stored order lines.

Error responses have `{ "code": "...", "message": "..." }`. Important statuses are `400` invalid request, `404` product/order not found, `409` insufficient stock or idempotency conflict, `415` unsupported content type, and `500` unexpected server failure. Error messages are client-safe and server exceptions/request bodies are not exposed.

## 6. Discovery service and search

Discovery owns only derived indexes and retrieval behavior. It reads a complete bounded catalog snapshot from the Commerce HTTP API when indexing and on search/recommendation requests. Every returned name, category, price and stock value is hydrated from the current Commerce response; Discovery does not cache authoritative prices or inventory.

### Product corpus and index lifecycle

Only published products are indexed. Each document is built as:

```text
{name}. {description} Tags: {comma-separated tags}
```

Documents are sorted by product ID. The corpus revision is a SHA-256 digest of the document-format version and length-prefixed product IDs/text. Changing the product text or document format changes the revision; changing only price or stock does not require re-embedding.

The default model is `nomic-embed-text:v1.5`; its expected manifest digest is pinned by the adapter. A configured model tag and observed digest are both part of the active vector-index identity. Nomic query and document inputs use the required `search_query:` and `search_document:` prefixes. The pinned evaluation model produces 768-dimensional vectors; the adapter validates matching model, item count, finite nonzero vectors and consistent dimensions rather than assuming arbitrary provider output is safe to index.

The scheduled index job runs immediately on startup and every 30 seconds by default. It:

1. Obtains one PostgreSQL transaction-scoped advisory lock so only one replica indexes at a time.
2. Reads Commerce pages (20 items/page, at most 50 pages, within a 3-second pagination budget).
3. Publishes the independently rebuildable keyword index.
4. Checks/warm-ups the configured Ollama model.
5. Embeds documents in batches of 16 when corpus/model/digest identity differs.
6. Publishes and activates the vector version only after all expected rows are present.

The database holds `index_state`, `keyword_document` rows with a GIN terms index, and `vector_document` rows with pgvector embeddings. Keywords and complete vector versions are published in separate transactions. A failed/partial embedding run cannot become the active vector revision; the job retries on a later schedule. A cold or unavailable encoder does not prevent the keyword index from being used.

### Semantic retrieval and category intent

`POST /api/search/semantic` accepts a nonblank query of at most 500 characters and an optional result limit from 1 to 50 (default 10; the storefront requests 12). The service takes one current catalog snapshot, derives the corpus revision, and uses the active vector index only when corpus revision, model tag and digest all match.

When semantic retrieval is available:

1. The query is embedded with the query prefix.
2. PostgreSQL ranks vectors by exact cosine similarity, using `1 - (embedding <=> query_vector)` and product ID as a deterministic tie-breaker.
3. Hits below `0.64` are removed.
4. Explicit category intent is applied before relevance selection.
5. For queries without explicit category intent, a result must be within `0.04` of the strongest eligible hit or share a query term with its product document. This removes weak semantic neighbors while retaining text-grounded matches.
6. Current Commerce product fields are attached and the requested limit is applied.

The `0.64` cutoff and `0.04` score band are POC calibrations for the pinned model and seed catalog. A score is a similarity value, not a probability or a guarantee of relevance. A healthy semantic search with no sufficiently relevant results returns `SEMANTIC` and an empty list; it does not replace the results with unrelated products.

Intent filtering currently recognizes:

| Query intent examples | Category constraint |
|---|---|
| `apparel`, `clothing`, `outfit` | `APPAREL` |
| `electronics`, `gadget`, `tech` | `ELECTRONICS` |
| `home`, `kitchen`, `decor` | `HOME` |
| `cup`, `mug`, `tumbler`, `glassware`, `bottle`, `vessel` | `DRINKWARE` |
| `drink` with `in`, `into`, or `from` | `DRINKWARE` |
| `drink`, `beverage`, `water`, `tea`, `juice`, `soda`, `kombucha` | `BEVERAGES` |
| `perfume`, `fragrance`, `cologne` | `BEAUTY` |

For example, “something to drink” is constrained to beverages, while “something to drink in” is constrained to drinkware. Generic “coffee” has no special category branch; text-grounded coffee products can survive even when their vector score is below the relative band, while weak unrelated neighbors are removed. Category rules apply to both semantic results and keyword fallback results.

### Keyword fallback

If the vector index is absent/stale, or Ollama/vector retrieval is unavailable, Discovery uses keyword overlap against the current catalog snapshot and returns `KEYWORD_FALLBACK`. Text is lowercased and split on non-letter/non-number delimiters; the stop words are `a`, `an`, `the`, `for`, `of`, `on`, `to`, `in`, `and`, `who`, `with`, and `someone`. A fallback score is the fraction of distinct query terms present in a product document. Results are ordered by score descending, then product ID.

The database GIN index is used when available. If it cannot supply results, the service uses the same tokenizer and ordering in memory for the already-fetched live catalog. A query with no matching terms can return zero results. Provider outage does not prevent Commerce checkout.

Commerce is still required for current product data. If its catalog cannot be read, Discovery returns an unavailable-service error rather than serving stale price/stock data.

### Related products

`GET /api/products/{id}/related?type=SIMILAR` supports the `SIMILAR` provider only. It loads the live source product and same-category candidates from Commerce, excludes the source, de-duplicates candidates, sorts by the number of shared tags (then product ID), and returns at most six with an explanatory reason. This is similarity, not collaborative filtering or “frequently bought together”; there is no co-purchase dataset. Categories with four catalog products normally have three related peers.

### Discovery API response and errors

Semantic search returns the original query, a `searchMode` (`SEMANTIC` or `KEYWORD_FALLBACK`), and result records containing `productId`, `name`, `score`, `price`, `category`, and `stockLevel`. A related-item response contains `type` and result records with product identity, current price/category/stock and a `reason`. Full field definitions and limits are in the [Discovery OpenAPI contract](backend/discovery-service/openapi.yaml).

Invalid search bodies, invalid limits, and unsupported related strategies return `400 INVALID_REQUEST`. A missing or unpublished related-product ID returns `404 PRODUCT_NOT_FOUND`. If Commerce cannot supply the live catalog, Discovery returns `503 CATALOG_UNAVAILABLE`. Unexpected failures return a client-safe `500 INTERNAL_ERROR`. Embedding-provider failures alone normally produce a `200` response in `KEYWORD_FALLBACK` mode.

### Current catalog

The seeded demo catalog has 24 products: four each in `ELECTRONICS`, `APPAREL`, `HOME`, `DRINKWARE`, `BEVERAGES`, and `BEAUTY`. Example IDs: `PRD-001` earbuds, `PRD-004` running shorts, `PRD-005` pour-over set, `PRD-015` sparkling water, `PRD-019` fragrance, and `PRD-023` glass tumbler. See the Commerce migrations for the complete product records and authoritative seed stock/prices.

## 7. Gateway routes and public API surface

The gateway routes page requests by path:

- `/cart`, `/checkout`, `/orders/*`, `/checkout-assets/*` → Checkout app.
- Other non-API paths, including `/`, `/search`, `/products/*`, `/discovery-assets/*` → Discovery app.

For API requests it removes `/api` and forwards:

- `/api/search/semantic` and `/api/products/{id}/related` → Discovery.
- `/api/products*` and `/api/orders*` → Commerce.
- Other `/api/*` requests are rejected; actuator endpoints are not exposed through the public gateway.

The proxy preserves request methods, bodies, query strings and ordinary headers, removes hop-by-hop headers, forwards W3C trace headers, disables API caching and returns a bounded `502` error when an upstream is unavailable. Requests have a 30-second proxy timeout.

`GET /healthz` is the gateway health probe. `GET /metrics` exposes only allowlisted browser error counters. `POST /api/telemetry` accepts only `{app: checkout|discovery, event: route_failure|submit_failure}`; payloads are capped at 512 bytes. It does not record query text, emails, product IDs or order IDs.

## 8. Observability and operations

### Health and metrics

- Commerce Actuator exposes health and metrics. Database health participates in its health response.
- Discovery exposes health, info, metrics and Prometheus metrics. Liveness checks the process; readiness checks Spring readiness and Discovery's database, not Ollama or Commerce.
- The Discovery `discovery.index.ready` gauge describes availability of an activated vector revision for the configured model; it is not a provider-liveness probe.
- A `200` in `KEYWORD_FALLBACK` mode is a degraded search mode, not a server error. A stock `409` is a business conflict, not a server error.

Important application metrics:

| Metric | What it measures |
|---|---|
| `commerce.checkout.attempts` | Checkout outcomes: `placed`, `replay`, `stock_conflict`, `key_conflict`, `product_not_found`, `invalid`, `unexpected_failure` |
| `discovery.search.latency` | Search latency tagged by `SEMANTIC`, `KEYWORD_FALLBACK` or `ERROR` |
| `discovery.search.empty` | Empty result counts tagged only by search mode |
| `discovery.embedding.failures` / `discovery.embedding.shortcircuits` | Embedding calls that fail or are skipped during cooldown/concurrency control |
| `discovery.index.ready` / `discovery.index.failures` | Active-index status and categorized refresh failures |
| Gateway `shopstream_browser_failures_total` | Browser route/submit error counts by allowlisted app/event |

W3C trace context is propagated across the gateway and service HTTP calls. Checkout creates a transaction observation and structured event correlated with the trace. Optional OTLP export is disabled by default; enabling it and starting Compose with the `telemetry` profile makes Jaeger available locally.

### Configuration and limits

Compose defaults include:

| Variable | Default | Purpose |
|---|---:|---|
| `SHOPSTREAM_PORT` | `8080` | Browser gateway host port |
| `COMMERCE_PORT` | `18081` | Direct local Commerce diagnostics/API |
| `DISCOVERY_PORT` | `18082` | Direct local Discovery diagnostics/API |
| `COMMERCE_PASSWORD` | `commerce-dev` | Local-only Commerce database password |
| `DISCOVERY_PASSWORD` | `discovery-dev` | Local-only Discovery database password |
| `EMBEDDING_MODEL` | `nomic-embed-text:v1.5` | Ollama embedding model tag |
| `EMBEDDING_MODEL_DIGEST` | model-specific default | Optional explicit expected artifact digest |
| `EMBEDDING_QUERY_TIMEOUT` | `5s` | Shopper query embedding timeout |
| `EMBEDDING_BATCH_TIMEOUT` | `180s` | Background indexing/warm-up timeout |
| `EMBEDDING_COOLDOWN` | `10s` | Provider failure cooldown |
| `EXPORT_TRACES` | `false` | Optional OTLP trace export |

Discovery additionally bounds Commerce calls to 500 ms connect / 1.5 s read, up to six concurrent catalog requests, 50 pages and a 3-second page budget; Ollama concurrency is capped at four requests. Search fetches the bounded full catalog on each request. This favors current catalog correctness for a small demo over large-catalog/high-QPS efficiency.

Local Compose database passwords are development defaults, not production secrets. Use environment overrides and do not expose management endpoints or the demo stack publicly.

## 9. Database ownership and persistence

| Database | Owner | Durable data |
|---|---|---|
| `commerce` | Commerce | Products, stock, purchase orders, order lines, idempotency fingerprints, order-number sequence |
| `discovery` | Discovery | Derived keyword documents, vector documents, model/corpus index state |

Both databases use named Docker volumes. `docker compose down` stops the stack without deleting the data volumes. Discovery indexes are derived and can be rebuilt; orders and stock are authoritative Commerce data and must not be treated as disposable in a real deployment.

Flyway is responsible for both schemas. Do not edit an applied migration to change a deployed schema; add a forward migration. Do not let Discovery write directly to Commerce storage.

## 10. Build, run and verify

### Run the complete local stack

Requirements: Docker with Linux containers, Docker Compose v2+, Java 17 and Maven 3.9+ for backend development, and Node.js 22+ for frontend/acceptance tooling.

From the repository root:

```sh
docker compose up -d --build
docker compose ps -a
```

Open `http://localhost:8080`. First start may download images, Maven dependencies and the default embedding model. The one-shot `model-pull` service must finish successfully for semantic mode; keyword fallback remains available if the model is unavailable. Stop without deleting stored data using:

```sh
docker compose down
```

### Component development and checks

From either backend service directory:

```sh
mvn spring-boot:run
```

Run backend verification from each service directory:

```sh
mvn verify
```

Both `verify` builds use Testcontainers with isolated PostgreSQL; Discovery also runs pgvector SQL/index integration checks. Docker is required and the configured demo database is not used by those isolated integration tests. Discovery additionally documents a fast deterministic `mvn test` subset; see the [Discovery service README](backend/discovery-service/README.md). Commerce's documented full verification command is `mvn clean verify`; see the [Commerce service README](backend/commerce-service/README.md).

From either frontend app directory:

```sh
npm ci
npm run lint
npm test
npm run build
```

The acceptance project runs against the running stack:

```sh
cd frontend/acceptance
npm ci
npx playwright install chromium
npm run quality
npm test
```

The real-model quality check requires semantic readiness and verifies representative search quality across all six categories, category exclusion, the minimum semantic score, weak-neighbor rejection, and same-category recommendations. The default Playwright run skips the provider-stop outage test. To include it on a disposable local Compose stack, set `CHECK_COMPOSE=1` before `npm test`; the test stops Ollama temporarily and restores it in a `finally` block. Acceptance tests create demo orders and consume seeded stock.

The GitHub workflow independently verifies both backend modules, both frontend builds/lints/tests, gateway/cart tests, full-stack Playwright acceptance and independent-release behavior.

## 11. Test coverage

- **Commerce unit/HTTP/integration tests:** catalog and order API behavior, validation, pagination/categories, order idempotency, stock rollback and concurrent last-unit purchase behavior using isolated PostgreSQL.
- **Discovery tests:** semantic and fallback behavior, model/index consistency, category intent, empty-result threshold behavior, live catalog contracts, related products and pgvector persistence/index coordination.
- **Architecture/contract tests:** Java module boundaries and provider-owned OpenAPI compatibility.
- **Frontend tests:** component behavior and consumer expectations for API responses.
- **Gateway tests:** allowlisted route dispatch, headers, API restrictions and browser telemetry payloads.
- **Acceptance tests:** contract validation through the gateway, live model ranking, expanded catalog, product/recommendation navigation, cart persistence across apps/refresh, lost-acknowledgement retry, scoped order lookup and optional provider outage behavior.

The live quality set is a small POC evaluation, not a universal relevance or fairness guarantee. Representative current results include:

| Query | Expected result family |
|---|---|
| `wireless listening for commuting` | `PRD-001` |
| `gift for someone who runs` | `PRD-004` / running apparel |
| `morning coffee ritual` | `PRD-005` |
| `coffee` | `PRD-005` and text-grounded coffee matches; weak unrelated neighbors excluded |
| `something to drink` | `BEVERAGES` |
| `something to drink in` | `DRINKWARE` |
| `perfume` | `BEAUTY` fragrances |
| `Toy Automobile` | Empty semantic results below threshold |
| `Some apparel for a Party` | Only relevant-enough APPAREL results, potentially empty |

## 12. Security, privacy and production boundaries

This stack is deliberately a local POC:

- Email plus an order number is not verified identity. Email-only order history/detail must not be exposed as public customer data.
- There is no user account, authentication, authorization, cross-device cart, payment gateway, shipping/tax calculation, or refund/cancellation workflow.
- There is no chat, RAG response generation, agent runtime, or assistant service. The architecture plan discusses an optional future assistant, but no such service is present in the implemented `backend/` tree or Compose stack.
- Similar items are catalog-based peers, not behavior-based cross-sells.
- Search is an exact vector scan suited to this 24-item corpus; full catalog reads per request, one current catalog snapshot, and current timeout/concurrency limits are not validated for large catalogs or high request volume.
- Model, corpus and cutoff changes require a refreshed quality evaluation. Similarity scores are not confidence probabilities.
- The seeded Compose database passwords are not production credentials. Backup/restore, retention, verified customer identity, abuse controls, load/SLO validation, high availability and deployment rollback procedures remain production work.
- Free-text queries and customer emails are not metric labels. Application and gateway diagnostics are designed to avoid logging shopper query text, request bodies, order numbers or email addresses.

For a larger or public deployment, preserve Commerce as the authority for prices, inventory and orders; add verified access controls before exposing order history; evaluate index refresh/read strategies for catalog scale; and keep any future generative assistant strictly grounded in retrieved, current Commerce data with explicit rules around order actions.
