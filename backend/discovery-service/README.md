# Discovery service
Java 17 / Spring Boot 3.5. Standalone Maven project; no code, migrations or build dependencies from Commerce. Public contract: `openapi.yaml`. The HTTP catalog is the source of all displayed product fields. Discovery never issues checkout requests or writes Commerce data.

## Run
From this directory:

```sh
mvn test                             # deterministic; no Docker, database or model
mvn verify                           # also runs migration/SQL and competing-job tests; Docker required
mvn spring-boot:run                  # requires its own pgvector database
java -Duser.timezone=UTC -jar target/discovery-service-1.0.0.jar # alternative after packaging
docker build -t shopstream/discovery:local .
```

Default HTTP port: `8080`. Standalone defaults: `COMMERCE_URL=http://localhost:8081`, `OLLAMA_URL=http://localhost:11434`, `SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/discovery`, `SPRING_DATASOURCE_USERNAME=discovery`, `SPRING_DATASOURCE_PASSWORD=discovery`. Override development credentials. Use `pgvector/pgvector:pg16`; Flyway's database role must be able to create the vector extension, or have an administrator install it first.

The app starts without Commerce or Ollama. A background refresh retries every 30 s (`INDEX_REFRESH_INTERVAL=PT30S`, `INDEX_INITIAL_DELAY=PT0S`). `GET /actuator/health/liveness` checks the process; `/actuator/health/readiness` checks Spring readiness and Discovery's DB only, not the current model, index, Commerce or a telemetry collector. The image's probe uses curl, 10 s interval, 3 s timeout, 45 s startup grace and 5 retries. Unavailable Commerce produces `503 CATALOG_UNAVAILABLE`; neither related nor search returns stale prices.

## Retrieval
- Use `ollama pull nomic-embed-text:v1.5`. The default `EMBEDDING_MODEL=nomic-embed-text:v1.5` verifies its full published manifest digest (`0a109f422b47e3a30ba2b10eca18548e944e8a23073ee3f3e947efcf3c45e59f`). Set `EMBEDDING_MODEL_DIGEST` explicitly for another artifact. Tag and observed digest are both part of the index version. Other Ollama models must support `/api/embed` and be suitable for the documented prefixes.
- One transaction-scoped PostgreSQL advisory lock covers pagination and generation across replicas. Commits of derived keyword rows and of the complete new vector version use separate short transactions. Failure leaves no partial version visible. Subsequent refreshes retry; current-price/stock changes don't trigger re-embedding. No model calls hold locks on catalog/order rows.
- Encode `search_document: {name}. {description} Tags: {tags}`, embed batches of 16, and issue `search_query: {query}`. Rank by exact cosine distance with product-ID tie breaks. No demo-query branches, synonyms or score boosts. On changed corpus, digest mismatch, missing index, cooldown or provider outage, search ranks current keyword matches by fraction of distinct non-stop query terms matched. The keyword GIN index and pre-index in-memory path use the same tokenizer and ordering. An unmatched lexical query legitimately has zero results.
- Apply a minimum cosine similarity of `0.64` to semantic hits. For queries without an explicit category intent, also require a hit to be within `0.04` of the strongest eligible hit or to share a query term with its product document. Explicit category intent is applied before limiting results ("something to drink" targets beverages; "something to drink in" targets drinkware). These are POC relevance gates, **not** probabilities or guarantees. When the vector index is healthy but no hit passes the gates, return `SEMANTIC` with an empty result list; do not disguise weak matches as a provider outage or substitute unrelated products.
- Governance and shopper transparency: use only published product text for retrieval; do not personalize or infer sensitive traits. Do not log free-text queries or expose them as metric labels. The UI distinguishes provider fallback from an empty semantic result, lets shoppers compare literal keyword results, and states when this catalog has no sufficiently relevant item. Pin the model and digest, retain in-scope and out-of-scope query evaluations, and recalibrate the cutoff whenever the model, corpus composition or embedding pipeline changes. Review false positives and false negatives before release; this small evaluation set is not proof of fairness or universal relevance.
- Every search fetches the bounded paginated live catalog (20/page, max 50 pages); this intentionally optimizes independence and correctness for the small POC catalog rather than high-QPS scalability. Request-time calls are not retried. Bulkheads: at most 6 concurrent catalog fetches and 4 provider requests per replica, no waiting queue. `HTTP_CONNECT_TIMEOUT=500ms`, `COMMERCE_READ_TIMEOUT=1500ms`, `EMBEDDING_QUERY_TIMEOUT=5s`, `EMBEDDING_BATCH_TIMEOUT=180s`, `EMBEDDING_COOLDOWN=10s`. The elected job checks Ollama's resident models and warms a cold encoder with the batch deadline even when the persisted vectors are current. Shoppers do not wait for this warm-up. A 3 s budget stops starting new catalog pages. For a larger catalog, replace full reads with Commerce-owned batch hydration and a revision feed.
- `SIMILAR` ranks up to six published same-category peers by overlap of tags and product ID, excludes the source, and explains each result. Sold-out items remain visible with their current stock. A smaller live category may have fewer than three peers.

## Checks and telemetry
For real model + exact SQL reranking against the twenty-four-product evaluation corpus: set `EVAL_OLLAMA_URL=http://localhost:11434` for the Maven process, pull the model, then run `mvn verify`. Without that variable the real-model case is explicitly skipped; Docker SQL tests still run. The real test requires all three top-three hits in `SEMANTIC` mode and prints the corresponding outage fallback ranks for the same queries. To check a running deployment, `python eval.py --discovery http://localhost:18082 --commerce http://localhost:18081` compares the actual search endpoint against Commerce keyword search and exits nonzero if any case fails. The keyword comparator is reported, not required to lose: literal terms in seed descriptions can match the intended products too.

Observed with the pinned 768-dimensional model, PostgreSQL 16/pgvector and the twenty-four-product fixture (no query-specific tuning):
- `wireless listening for commuting`: semantic `PRD-001`; keyword fallback `PRD-001`.
- `gift for someone who runs`: semantic `PRD-004`; keyword fallback `PRD-004, PRD-008`.
- `morning coffee ritual`: semantic `PRD-005`; keyword fallback `PRD-005`.
- `something to drink`: semantic beverages `PRD-015, PRD-016, PRD-017`; drinkware is excluded by category intent.
- `something to drink in`: semantic drinkware `PRD-023, PRD-024, PRD-025, PRD-026`; beverages are excluded by category intent.
- `perfume`: semantic fragrances `PRD-021, PRD-020, PRD-019, PRD-022`.

`/actuator/metrics` uses these names (`/actuator/prometheus` exports normalized names):
- `discovery.search.latency` timer; `mode=SEMANTIC|KEYWORD_FALLBACK|ERROR`. Timer count is the request count by mode.
- `discovery.search.empty` counter tagged only by `mode`, for monitoring no-result rates without recording query text.
- `discovery.embedding.failures`, `discovery.embedding.shortcircuits`; `operation=identity|document|query|warmup`.
- `discovery.index.ready` gauge: an activated embedding revision exists for the last indexed corpus and configured model; sampled after each scheduled attempt. Not a provider-liveness probe.
- `discovery.index.failures` (`dependency=commerce|embedding|index`), `discovery.unexpected.failures`; HTTP client/server observations are also enabled.

Micrometer/OTel propagates W3C trace context using instrumented `RestClient` instances. OTLP export is off by default; set `OTEL_EXPORT_ENABLED=true` and `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://collector:4318/v1/traces` to export. ECS JSON application logs report dependency categories and exception *types*, not request bodies, free-text queries, product identifiers or downstream error bodies. Keep actuator behind the internal service boundary.
