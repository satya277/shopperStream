# ShopStream

A shopper can describe a need, open a real catalog result, follow a related item and buy it. Search can degrade to keyword matching; placing an order never depends on the embedding model. This is a local engineering POC with 24 seeded products across electronics, apparel, home, drinkware, beverages and beauty.

See [the technical documentation](TECHNICAL_DOCUMENTATION.md) for the implemented architecture, data flows, APIs, search/indexing behavior, checkout integrity, operations and current limitations.

## Run the store
Install Docker with Linux containers and Compose v2 or newer. From this directory:

```sh
docker compose up -d --build
```

Open [the storefront](http://localhost:8080). The first run downloads build dependencies, images and the 274 MB `nomic-embed-text:v1.5` model. A cold download is **not** guaranteed to finish in five minutes. Checkout is available once Commerce and the two route apps are up. The background indexer retries after Commerce or Ollama becomes ready; until then the storefront labels keyword results. `docker compose ps -a` shows health; the one-shot `model-pull` should finish with exit code 0. If its download failed, run `docker compose run --rm model-pull`.

To time a full start, including a real semantic search and both route bundles, run `node frontend/acceptance/quickstart.mjs` (Node 22+). Use `docker compose down` to stop without deleting orders or the model. Port overrides: `SHOPSTREAM_PORT`, `COMMERCE_PORT`, `DISCOVERY_PORT`. Override the two local database passwords using `COMMERCE_PASSWORD` and `DISCOVERY_PASSWORD` before initializing volumes. No cloud API key is needed.

## Shopper walkthrough
1. Search for **gift for someone who runs**. Compare it to [the literal catalog filter](http://localhost:8080/api/products?q=gift%20for%20someone%20who%20runs). Shorts or hoodie should appear in the semantic top three.
2. Open one of those results and then a *different* product from its related strip. Add that item, follow Cart and refresh. Review quantity and subtotal.
3. Check out with a demo email. Keep the order number and use [order lookup](http://localhost:8080/orders/lookup) with the same email. Leave the number blank for history. Receipt prices are snapshots.
4. To demonstrate degraded operation, `docker compose stop ollama`, search for `coffee`, and look for the keyword badge. Checkout still works. `docker compose start ollama` restores the provider. This does not require re-seeding stock.

The dated setup, verification and video evidence belongs in [the demo handoff](demo/README.md).

## Ownership and contracts
- [Commerce](backend/commerce-service/README.md) owns products, inventory and durable orders in one PostgreSQL database. [Commerce OpenAPI](backend/commerce-service/openapi.yaml) specifies pagination, checkout, replay, history and email-scoped detail.
- [Discovery](backend/discovery-service/README.md) owns derived text and pgvector indexes in another database. It consumes only Commerce HTTP. [Discovery OpenAPI](backend/discovery-service/openapi.yaml) specifies ranked results and recommendations.
- `frontend/discovery-app`: `/`, `/search`, `/products/:id`, `/discovery-assets/`. `frontend/checkout-app`: `/cart`, `/checkout`, `/orders/lookup`, `/orders/:orderNumber`, `/checkout-assets/`. Both serve deep links. They communicate through [the v1 session cart](frontend/cart-v1.schema.json); neither owns catalog prices.
- `frontend/gateway`: same-origin route dispatch, `/api` prefix removal, W3C header forwarding and allowlisted browser error counts. Local diagnostic ports: [Commerce health](http://localhost:18081/actuator/health), [Discovery health](http://localhost:18082/actuator/health), [browser metrics](http://localhost:8080/metrics).
- [ADR.md](ADR.md) records options, decisions, consequences and production exclusions. There is no payment step or chat dependency.

## Tests and independent delivery
From either Spring service: `mvn verify` (Java 17+, Maven 3.9+, Docker for isolated PostgreSQL tests), `mvn package` for its jar, `mvn spring-boot:run` for development with that service's connection settings. From either React app: `npm ci`, `npm test`, `npm run lint`, `npm run build`; `dist/` contains that app's artifact. Serve through the same-origin gateway for cross-app navigation. The edge runs with `node frontend/gateway/gateway.mjs` when all four upstream URL variables from Compose are set. Test it with `node --test frontend/gateway/gateway.test.mjs`.

For frontend development, start the Compose stack and run `npm run dev` in the app being edited. Its Vite server proxies `/api` and sibling-owned routes to `127.0.0.1:8080`, keeping the cart on one origin. For direct cross-origin calls when developing a Spring service, `SPRING_PROFILES_ACTIVE=dev` permits its local Vite origin(s); the normal profile does not enable cross-origin reads.

From `frontend/acceptance` against the running stack:

```sh
npm ci
npx playwright install chromium
npm run quality
npm test
npm run demo
```

For the full local outage and trace assertions set `CHECK_COMPOSE=1` (`$env:CHECK_COMPOSE='1'` in PowerShell) before `npm test`. The outage test restores Ollama in `finally`. The browser tests place real demo orders; use a local demo stack with stock. `npm run demo` records a captioned five-minute WebM under `demo/`. Quality checks compare three identical literal/semantic queries on the expanded catalog; there are no per-query rules or score boosts. The Nomic adapter prefixes queries with `search_query:` and documents with `search_document:` and validates the model digest. See Discovery's README for token fallback, digest handling and index activation.

The [verification workflow](.github/workflows/verify.yml) runs Java module boundaries, adapter/transaction tests, independent frontend tests/builds and the full-stack acceptance checks. For an independent rollout: `docker compose up -d --no-deps --build checkout-app` (or any of the four app/service names). Keep the previous image under a version tag; set the component's `*_TAG` and use `docker compose up -d --no-deps --no-build <service>` to switch it back. Run `node frontend/acceptance/independent-release.mjs` on the demo stack to replace each deployable separately, compare sibling container IDs and read back the same order. Keep schema changes backward compatible while multiple versions may be live.

## Diagnostics and limits
`commerce.checkout.attempts` distinguishes `placed`, `replay`, `stock_conflict` and unexpected failures. `discovery.search.latency` is tagged by mode; `discovery.embedding.failures` and `discovery.index.ready` explain degradation. A fallback `200` and a stock `409` are not server outages. Browser failures are counted without the URL, query, email or product/order ID. On checkout, compare the trace ID in DevTools' `traceparent` request header to `docker compose logs commerce`. To also export spans locally, set `EXPORT_TRACES=true` and run `docker compose --profile telemetry up -d`; [Jaeger](http://localhost:16686) is optional.

Do not expose email-only history on a public deployment. Verified ownership, abuse controls, data retention, tested restore/rollback, load limits and traffic-based SLOs are production work, not properties established by this demo.
