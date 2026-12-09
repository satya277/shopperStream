# Commerce service

Independent Java 17 / Spring Boot 3.5 service. Its only runtime dependency is its own PostgreSQL database. Flyway applies the schema and seeds the 24-product catalog on startup. See [the HTTP contract](openapi.yaml).

## Run

From `backend/commerce-service`, set `SPRING_DATASOURCE_URL` (for example `jdbc:postgresql://localhost:5432/commerce`), `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` for a dedicated Commerce database. The database user must be able to create and modify tables and sequences in its schema.

```sh
mvn spring-boot:run
```

Alternatively, build with `docker buildx build --load -t shopstream-commerce .` and run the image on the database's Docker network with the same three variables and `-p 8080:8080`. `--load` makes the tagged image available locally even with a container-based Buildx builder. Use the database container's network name, not `localhost`, in the JDBC URL. The non-root Alpine runtime includes `curl`. Its built-in health check calls `http://127.0.0.1:8080/actuator/health` and includes database health.

## Verify

```sh
mvn clean verify
```

Requires JDK 17+, Maven 3.9+, and a running Linux-container Docker engine. PostgreSQL integration tests use a fresh Testcontainers instance on a random port, never the configured application database. The race tests hold an inventory row until two distinct sessions are blocked in PostgreSQL before letting the requests complete. No H2 replacement or silently skipped Docker suite.

## Checkout guarantees

Use the same `Idempotency-Key` for retries of one intent, a fresh key for a new purchase. The server validates positive integral quantities, aggregates by product ID, lowercases the validated customer email, and hashes that canonical request. Under `READ COMMITTED`, requests with a shared key first acquire a PostgreSQL transaction advisory lock, then read the committed order. Original submissions reserve rows in ascending product-ID order; inventory decrements, the unique key, `PLACED` order, and immutable name/price snapshots commit together. Failed transactions consume neither stock nor keys; public order numbers are not guaranteed gapless. No price is accepted from a client.

Product listing and detail include sold-out products with `OUT_OF_STOCK`. History and detail require the purchaser's email. This is demo lookup, not authenticated production access.

## Observe

`GET /actuator/metrics/commerce.checkout.attempts` breaks attempts reaching checkout down by `outcome`: `placed`, `replay`, `stock_conflict`, `key_conflict`, `product_not_found`, `invalid`, or `unexpected_failure`. HTTP-level malformed requests are also visible through the standard HTTP request timer. `commerce.checkout` times the transaction and creates a nested span under the incoming W3C `traceparent`. ECS JSON checkout events include trace/span correlation and a fixed event name, not the body, query, email, idempotency key or order number.

OTLP export is optional: set `OTEL_EXPORT_ENABLED=true` and `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://collector:4318/v1/traces`. A local viewer is not required for checkout, health, metrics or logs. Keep the management endpoints on your internal network.
