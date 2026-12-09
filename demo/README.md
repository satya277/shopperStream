# Demo handoff

The walkthrough uses the real local encoder, pgvector index, both route apps and PostgreSQL orders. It does not intercept requests or substitute fixture results. The only simulated failure in the *tests* is the lost order acknowledgement: Playwright first waits for the real `201`, drops its response, reloads checkout and verifies that Commerce replays that same order.

## Reproduce
1. Follow the [quickstart](../README.md). Run `node frontend/acceptance/quickstart.mjs` to measure through semantic readiness. Note whether images, Maven/npm layers and the model volume were already populated. Do not equate container startup with a usable semantic index.
2. From `frontend/acceptance`, run `npm ci`, `npx playwright install chromium`, then `npm run quality`. Each row prints the literal product IDs and the semantic top three.
3. Set `CHECK_COMPOSE=1` and run `npm test` on the local demo stack. This places orders, checks OpenAPI responses, interrupts and restores Ollama, inspects the fallback counter, and matches an outgoing browser trace to Commerce logs.
4. `npm run demo` records `demo/shopstream.webm`. For an installed Microsoft Edge browser use `BROWSER_CHANNEL=msedge` after installing Playwright's encoder (`npx playwright install ffmpeg`).

## Recording guide
- **0:00–1:22:** browse, run the gift query, compare its literal and semantic results, show the top-three evaluation.
- **1:22–2:24:** open the relevant product, follow a same-category recommendation and add that item.
- **2:24–3:22:** refresh the cross-app cart, change quantity, review live subtotal and provide a demo email.
- **3:22–4:00:** place the order, show the committed number and the trace context used by the browser.
- **4:00–5:00:** fetch the receipt by email and public order number; explain snapshots and production limits.

## Setup measurement
December 9, 2026, Windows 11 / Docker Desktop Linux, empty starting image cache: bringing up just the two databases, Ollama and its model-pull job took **9 min 54 s**, before application readiness. The five-minute target was therefore missed on this cold machine. Model inventory subsequently confirmed `nomic-embed-text:v1.5`, ID `0a109f422b47`, 274 MB. Do not present a cached rerun as a cold-install result.

## Verified retrieval and checkout
On December 9, the live gateway returned `SEMANTIC` for all three queries. The identical literal Commerce queries returned no matches. Across twenty-four catalog items, the measured top three were:

- Wireless listening for commuting: **PRD-001** (earbuds).
- Gift for someone who runs: **PRD-004** (shorts). Lower-scoring hoodie neighbors are suppressed by the 0.64 cutoff.
- Morning coffee ritual: **PRD-005** (pour-over set).
- Something to drink: **PRD-015** (sparkling mineral water), PRD-016 (ginger lemon kombucha), PRD-017 (hibiscus iced tea); ceramic drinkware is excluded.
- Something to drink in: **PRD-023** (double-walled glass tumbler), PRD-024 (insulated travel mug), PRD-025 (ceramic tea cup set), PRD-026 (water bottle); beverages are excluded by category intent.
- Perfume: **PRD-021**, PRD-020, PRD-019 and PRD-022 (fragrance products).

The independent encoder preflight, PostgreSQL/pgvector integration test and gateway HTTP evaluation agreed on these rankings. `npm run quality` checks representative shopper queries across all six categories, the 0.64 semantic floor, category exclusion, weak-neighbor rejection for unclassified queries, and distinct explained recommendations. A `200` labeled `KEYWORD_FALLBACK` does not count as a semantic pass.

Commerce passed 30 isolated checks, including two buyers racing for the final unit, rollback of multi-line orders, replay after a lost response, snapshot prices, and email-scoped retrieval. Both frontend builds passed their own unit tests (8 Discovery and 12 Checkout).
