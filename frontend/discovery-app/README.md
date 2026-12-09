# ShopStream Discovery

Standalone React 18/Vite route app for `/`, `/search?q=…`, and `/products/:id`. The category filter and catalog pagination are URL-backed. Search calls Discovery; **Compare with keyword search** sends the same text to Commerce's `q` filter. Recommendations include their reason and open another product page. Price and availability come from the API, not the cart.

Run from this directory using Node 22.12+:

```sh
npm ci
npm test
npm run lint
npm run build
```

`npm run dev` serves Discovery at `http://localhost:5173/`. It forwards `/api` and Checkout routes to the running gateway at `127.0.0.1:8080` so both apps can use the same tab's cart. For an isolated Linux build, lint, and test run, use `docker build --target verify .` from this directory. The default Docker target serves HTML on deep links, owns `/discovery-assets/`, and exposes `/healthz` on port 80.

The only cross-app browser contract is `sessionStorage["shopstream.cart.v1"]`: `{version:1,lines:[{productId,quantity}]}`. The app ignores additive fields, aggregates duplicate lines, and never saves catalog prices. The fixture in `src/fixtures` exercises a neighboring checkout writer against the current discovery reader and validates the reverse handoff against the previous minimal shape.

For browser automation, `data-testid` values are `search-input`, `search-submit`, `search-result`, `fallback-badge`, `related-item`, `add-to-cart`, and `cart-link`. `route_failure` and `submit_failure` events contain only the app and event name.
