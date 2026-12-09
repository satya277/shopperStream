# ShopStream Checkout

Standalone React 18/Vite route app for `/cart`, `/checkout`, `/orders/lookup`, and `/orders/:orderNumber`. The cart fetches authoritative Commerce prices and availability. Receipts show the order's historical line names, unit prices, and subtotal. On the lookup screen, leaving the number blank retrieves email-scoped order history.

Run from this directory using Node 22.12+:

```sh
npm ci
npm test
npm run lint
npm run build
```

`npm run dev` serves Checkout at `http://localhost:5174/cart`. It forwards `/api` and Discovery routes to the running gateway at `127.0.0.1:8080` so both apps can use the same tab's cart. For an isolated Linux build, lint, and test run, use `docker build --target verify .` from this directory. The default Docker target serves HTML on deep links, owns `/checkout-assets/`, and exposes `/healthz` on port 80. Checkout has no runtime imports from Discovery.

`sessionStorage["shopstream.cart.v1"]` contains only `{version:1,lines:[{productId,quantity}]}`. Compatible additive fields are accepted but not used to compute prices. Before sending a placement, checkout saves the exact body and `Idempotency-Key` in a checkout-private session record. If the acknowledgement is lost or incomplete, **Retry order** resends that attempt, including after reload or when stock drops to zero. A new email or edited cart represents a different order. Every placement carries a W3C `traceparent`; failure telemetry contains no buyer, query, or order identifiers.

The local Commerce fixture and component tests cover historical prices, additive fields, stock conflicts, and lost acknowledgements. Stable `data-testid` values include `checkout-link`, `checkout-email`, `place-order` (also the retry control), `order-number`, `lookup-number`, `lookup-email`, and `lookup-submit`. Cart quantity buttons are labelled by action and product name.
