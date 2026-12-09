package io.shopstream.commerce;

import com.fasterxml.jackson.databind.*;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.*;
import java.sql.Connection;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.*;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureObservability
@ExtendWith(OutputCaptureExtension.class)
class CommerceHttpTest {
    @Container static final PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("commerce_isolated_test")
            .withStartupTimeout(Duration.ofMinutes(3));
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", pg::getJdbcUrl);
        r.add("spring.datasource.username", pg::getUsername);
        r.add("spring.datasource.password", pg::getPassword);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired DataSource dataSource;
    @Autowired ObjectMapper json;
    @Autowired MeterRegistry meters;
    static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    static final String EMAIL = "buyer@example.test";
    static final String LOOKUP = "?customerEmail=" + EMAIL;
    record Reply(int status, JsonNode body) {}

    @BeforeEach void resetTestDatabase() {
        // Never allow destructive setup to target a developer's database.
        assertThat(db.queryForObject("select current_database()", String.class)).isEqualTo("commerce_isolated_test");
        db.update("delete from order_lines");
        db.update("delete from purchase_orders");
        db.update("update products set stock_level=45, price=79.99, name='Wireless Earbuds Pro' where id='PRD-001'");
        db.update("update products set stock_level=120 where id='PRD-002'");
    }

    String body(String email, Object... pairs) {
        var root = json.createObjectNode().put("customerEmail", email);
        var lines = root.putArray("lines");
        for (int i = 0; i < pairs.length; i += 2)
            lines.addObject().put("productId", (String) pairs[i]).put("quantity", (Integer) pairs[i + 1]);
        return root.toString();
    }
    Reply send(String path, String key, String body) throws Exception {
        return send(path, key, body, null);
    }
    Reply send(String path, String key, String body, String trace) throws Exception {
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(25));
        if (key != null) req.header("Idempotency-Key", key);
        if (trace != null) req.header("traceparent", "00-" + trace + "-1122334455667788-01");
        if (body != null) req.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        var res = HTTP.send(req.build(), HttpResponse.BodyHandlers.ofString());
        return new Reply(res.statusCode(), json.readTree(res.body()));
    }
    Reply post(String key, String body) throws Exception { return send("/orders", key, body); }
    Reply get(String path) throws Exception { return send(path, null, null); }
    int stock(String id) { return db.queryForObject("select stock_level from products where id=?", Integer.class, id); }
    int orders() { return db.queryForObject("select count(*) from purchase_orders", Integer.class); }
    void error(Reply res, int status, String code) {
        assertThat(res.status()).isEqualTo(status);
        assertThat(res.body().size()).isEqualTo(2);
        assertThat(res.body().path("code").asText()).isEqualTo(code);
        assertThat(res.body().path("message").asText()).isNotBlank().doesNotContain("@", "PRD-", "jdbc", "java.");
    }

    @Test void catalogContractsAndHealth() throws Exception {
        assertThat(get("/actuator/health").body().path("status").asText()).isEqualTo("UP");
        var page = get("/products");
        assertThat(page.status()).isEqualTo(200);
        assertThat(page.body().path("totalElements").intValue()).isEqualTo(24);
        assertThat(page.body().path("totalPages").intValue()).isEqualTo(2);
        assertThat(page.body().path("page").intValue()).isZero();
        assertThat(page.body().path("size").intValue()).isEqualTo(20);
        for (var c : List.of("electronics", "apparel", "home", "beverages", "beauty", "drinkware"))
            assertThat(get("/products?category=" + c).body().path("totalElements").intValue()).isEqualTo(4);
        var p = get("/products/PRD-001").body();
        assertThat(p).isEqualTo(page.body().path("content").get(0));
        assertThat(p.path("sku").textValue()).isEqualTo("SKU-ELEC-001");
        assertThat(p.path("price").isNumber()).isTrue();
        assertThat(p.path("stockLevel").isInt()).isTrue();
        assertThat(p.path("tags").get(1).textValue()).isEqualTo("commute");
        assertThat(get("/products?page=1&size=1").body().path("content").get(0).path("id").asText()).isEqualTo("PRD-002");
        assertThat(get("/products?category=electronics&q=COMMUTE").body().path("totalElements").asInt()).isEqualTo(1);
        assertThat(get("/products?category=electronics&q=noise").body().path("totalElements").asInt()).isZero();
        assertThat(get("/products?q=%25").body().path("totalElements").asInt()).isZero();
        error(get("/products/absent"), 404, "PRODUCT_NOT_FOUND");
    }

    @Test void canonicalReplaySnapshotsAndPrivateLookup() throws Exception {
        String key = "historical-order";
        var first = post(key, body(EMAIL.toUpperCase(Locale.ROOT), "PRD-002", 1, "PRD-001", 2, "PRD-001", 1));
        assertThat(first.status()).isEqualTo(201);
        var order = first.body();
        assertThat(order.path("status").textValue()).isEqualTo("PLACED");
        assertThat(order.path("subtotal").isNumber()).isTrue();
        assertThat(order.path("subtotal").decimalValue()).isEqualByComparingTo("274.96");
        assertThat(order.path("lines").size()).isEqualTo(2);
        var line = order.path("lines").get(0);
        assertThat(line.path("productId").asText()).isEqualTo("PRD-001");
        assertThat(line.path("productName").asText()).isEqualTo("Wireless Earbuds Pro");
        assertThat(line.path("quantity").intValue()).isEqualTo(3);
        assertThat(line.path("unitPrice").decimalValue()).isEqualByComparingTo("79.99");
        db.update("update products set price=0.01, name='Renamed' where id='PRD-001'");
        var replay = post(key, body(EMAIL, "PRD-001", 3, "PRD-002", 1));
        assertThat(replay.status()).isEqualTo(200);
        assertThat(replay.body()).isEqualTo(order);
        String url = "/orders/" + order.path("orderNumber").asText();
        assertThat(get(url + LOOKUP).body()).isEqualTo(order);
        assertThat(get("/orders" + LOOKUP).body().get(0)).isEqualTo(order);
        error(get(url + "?customerEmail=other@example.test"), 404, "ORDER_NOT_FOUND");
        assertThat(get("/orders?customerEmail=other@example.test").body().size()).isZero();
        error(post(key, body(EMAIL, "PRD-001", 2)), 409, "IDEMPOTENCY_CONFLICT");
        error(post(key, body("other@example.test", "PRD-001", 3, "PRD-002", 1)), 409, "IDEMPOTENCY_CONFLICT");
        assertThat(orders()).isOne();
        assertThat(stock("PRD-001")).isEqualTo(42);
    }

    @Test void multiLineFailureRollsBackStockAndKey() throws Exception {
        var cart = body(EMAIL, "PRD-002", 121, "PRD-001", 2);
        error(post("retry-after-restock", cart), 409, "INSUFFICIENT_STOCK");
        assertThat(stock("PRD-001")).isEqualTo(45);
        assertThat(stock("PRD-002")).isEqualTo(120);
        assertThat(orders()).isZero();
        assertThat(db.queryForObject("select count(*) from order_lines", Integer.class)).isZero();
        db.update("update products set stock_level=121 where id='PRD-002'");
        assertThat(post("retry-after-restock", cart).status()).isEqualTo(201);
        assertThat(stock("PRD-002")).isZero();
    }

    @Test void deferredDatabaseFailureRollsBackAtCommit(CapturedOutput output) throws Exception {
        db.execute("""
                create function reject_test_commit() returns trigger language plpgsql as $$
                begin raise exception 'test-sensitive-database-detail'; end; $$""");
        try {
            db.execute("""
                    create constraint trigger reject_test_commit after insert on purchase_orders
                    deferrable initially deferred for each row execute function reject_test_commit()""");
            var failure = post("late-failure", body(EMAIL, "PRD-001", 2, "PRD-002", 1));
            error(failure, 500, "INTERNAL_ERROR");
            assertThat(failure.body().toString()).doesNotContain("test-sensitive-database-detail");
            assertThat(stock("PRD-001")).isEqualTo(45);
            assertThat(stock("PRD-002")).isEqualTo(120);
            assertThat(orders()).isZero();
            assertThat(db.queryForObject("select count(*) from order_lines", Integer.class)).isZero();
            assertThat(meters.get("commerce.checkout.attempts").tag("outcome","unexpected_failure").counter().count()).isPositive();
            assertThat(output.getAll()).doesNotContain("test-sensitive-database-detail");
        } finally { db.execute("drop function reject_test_commit() cascade"); }
        assertThat(post("late-failure", body(EMAIL, "PRD-001", 2, "PRD-002", 1)).status()).isEqualTo(201);
    }

    // Hold the first product row until *both* independent server transactions are waiting
    // inside PostgreSQL. This proves overlap rather than hoping that two threads race.
    List<Reply> race(Callable<Reply> left, Callable<Reply> right) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (var stmt = blocker.createStatement()) {
                stmt.execute("select 1 from products where id='PRD-001' for update");
            }
            var a = pool.submit(left);
            var b = pool.submit(right);
            try {
                await().atMost(Duration.ofSeconds(10)).until(() -> db.queryForObject("""
                        select count(*) from pg_stat_activity where datname=current_database()
                        and state='active' and wait_event_type='Lock'
                        """, Integer.class) >= 2);
            } finally { blocker.rollback(); }
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
    }

    @Test void concurrentBuyersCannotOversellLastUnit() throws Exception {
        db.update("update products set stock_level=1 where id='PRD-001'");
        String cart = body(EMAIL, "PRD-001", 1);
        var replies = race(() -> post("buyer1", cart), () -> post("buyer2", cart));
        assertThat(replies).extracting(Reply::status).containsExactlyInAnyOrder(201, 409);
        error(replies.stream().filter(r -> r.status() == 409).findFirst().orElseThrow(), 409, "INSUFFICIENT_STOCK");
        assertThat(stock("PRD-001")).isZero();
        assertThat(get("/products/PRD-001").body().path("status").asText()).isEqualTo("OUT_OF_STOCK");
        assertThat(orders()).isOne();
    }

    @Test void simultaneousEquivalentRetryCommitsOnce() throws Exception {
        var replies = race(() -> post("racing-key", body(EMAIL, "PRD-002", 1, "PRD-001", 2)),
                () -> post("racing-key", body(EMAIL, "PRD-001", 1, "PRD-002", 1, "PRD-001", 1)));
        assertThat(replies).extracting(Reply::status).containsExactlyInAnyOrder(201, 200);
        assertThat(replies.get(0).body()).isEqualTo(replies.get(1).body());
        assertThat(stock("PRD-001")).isEqualTo(43);
        assertThat(stock("PRD-002")).isEqualTo(119);
        assertThat(orders()).isOne();
    }

    @ParameterizedTest @ValueSource(strings = {
        "{", "null", "{}", "{\"customerEmail\":\"no-at\",\"lines\":[{\"productId\":\"PRD-001\",\"quantity\":1}]}",
        "[]", "[null]", "[{}]", "[{\"productId\":\"PRD-001\",\"quantity\":0}]", "[{\"productId\":123,\"quantity\":1}]",
        "[{\"productId\":\"PRD-001\",\"quantity\":-1}]", "[{\"productId\":\"PRD-001\",\"quantity\":1.5}]",
        "[{\"productId\":\"PRD-001\",\"quantity\":\"1\"}]", "[{\"productId\":\"PRD-001\",\"quantity\":2147483648}]",
        "[{\"productId\":\"PRD-001\",\"quantity\":1,\"quantity\":2}]",
        "[{\"productId\":\"PRD-001\",\"quantity\":1,\"unitPrice\":0}]",
        "[{\"productId\":\"PRD-001\",\"quantity\":2147483647},{\"productId\":\"PRD-001\",\"quantity\":1}]"
    })
    void malformedRequestsAreSafe(String invalid) throws Exception {
        String raw = invalid.startsWith("[") ? "{\"customerEmail\":\""+EMAIL+"\",\"lines\":"+invalid+"}" : invalid;
        error(post("validation", raw), 400, "INVALID_REQUEST");
        assertThat(orders()).isZero();
        assertThat(stock("PRD-001")).isEqualTo(45);
    }

    @Test void malformedHeadersAndQueryParameters() throws Exception {
        String cart = body(EMAIL, "PRD-001", 1);
        error(post(null, cart), 400, "INVALID_REQUEST");
        error(post("a b", cart), 400, "INVALID_REQUEST");
        error(post("x".repeat(129), cart), 400, "INVALID_REQUEST");
        error(post("missing", body(EMAIL, "UNKNOWN", 1)), 404, "PRODUCT_NOT_FOUND");
        for (var path : List.of("/products?page=-1","/products?size=0","/products?size=101","/products?page=abc",
                "/orders", "/orders?customerEmail=invalid", "/orders/fake?customerEmail="))
            error(get(path), 400, "INVALID_REQUEST");
    }

    @Test void checkoutEmitsSafeCorrelatedJsonAndOutcomeMetrics(CapturedOutput output) throws Exception {
        var trace = "00112233445566778899aabbccddeeff";
        var cart = body(EMAIL, "PRD-001", 1);
        var placed = send("/orders", "telemetry-key", cart, trace);
        assertThat(placed.status()).isEqualTo(201);
        assertThat(post("telemetry-key", cart).status()).isEqualTo(200);
        error(post("conflict", body(EMAIL, "PRD-001", 99)), 409, "INSUFFICIENT_STOCK");
        for (String outcome : List.of("placed", "replay", "stock_conflict"))
            assertThat(meters.get("commerce.checkout.attempts").tag("outcome", outcome).counter().count()).isGreaterThanOrEqualTo(1);
        var log = output.getAll().lines().filter(s -> s.contains("checkout.placed") && s.contains(trace)).findFirst();
        assertThat(log).isPresent();
        var event = json.readTree(log.get());
        assertThat(event.path("message").asText()).isEqualTo("checkout.placed");
        assertThat(log.get()).doesNotContain(EMAIL, "telemetry-key", "PRD-001", placed.body().path("orderNumber").asText());
    }
}
