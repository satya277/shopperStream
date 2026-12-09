package com.shopstream.discovery.adapter;

import com.shopstream.discovery.application.*;
import com.shopstream.discovery.DiscoveryApplication;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.utility.DockerImageName;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Testcontainers
class PgIndexIT {
    @Container static final PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))
            .withTmpFs(Map.of("/var/lib/postgresql/data","rw,size=192m"))
            .withStartupTimeout(Duration.ofMinutes(4));
    static PgIndex index;
    static JdbcTemplate db;
    static List<Catalog.Product> products;
    Catalog catalog;

    @BeforeAll static void migrate() throws Exception {
        var ds = new DriverManagerDataSource(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        db = new JdbcTemplate(ds);
        index = new PgIndex(db,new DataSourceTransactionManager(ds));
        try (var lines = new BufferedReader(new InputStreamReader(
                PgIndexIT.class.getResourceAsStream("/evaluation-catalog.tsv"),StandardCharsets.UTF_8))) {
            products = lines.lines().map(line -> {
                var p = line.split("\t");
                return new Catalog.Product(p[0],"sku",p[1],"short",p[2],"category",BigDecimal.TEN,3,List.of(p[3].split(",")),"ACTIVE");
            }).toList();
        }
    }
    @BeforeEach void reset() {
        db.update("TRUNCATE keyword_document,vector_document");
        db.update("UPDATE index_state SET keyword_revision=NULL,vector_revision=NULL,model_tag=NULL,model_digest=NULL");
        catalog = mock(Catalog.class); when(catalog.list("")).thenReturn(products);
    }
    @Test void appBootsAndIsReadyWithoutCommerceOrOllama() {
        try (var context = new SpringApplicationBuilder(DiscoveryApplication.class).run(
                "--server.port=0","--spring.datasource.url="+pg.getJdbcUrl(),"--spring.datasource.username="+pg.getUsername(),
                "--spring.datasource.password="+pg.getPassword(),"--discovery.commerce.url=http://127.0.0.1:1",
                "--discovery.ollama.url=http://127.0.0.1:1","--discovery.index.initial-delay=PT1H")) {
            int port = ((ServletWebServerApplicationContext)context).getWebServer().getPort();
            var client = RestClient.create("http://127.0.0.1:"+port);
            assertThat(client.get().uri("/actuator/health/readiness").retrieve().body(String.class)).contains("\"UP\"");
            assertThat(client.get().uri("/actuator/health/liveness").retrieve().body(String.class)).contains("\"UP\"");
            assertThatThrownBy(() -> client.post().uri("/search/semantic").body(Map.of("query","coffee")).retrieve().toBodilessEntity())
                    .isInstanceOf(org.springframework.web.client.HttpServerErrorException.ServiceUnavailable.class);
        }
    }
    @Test void onlyOneReplicaRunsAndReleasedLockCanBeRetried() throws Exception {
        var entered = new CountDownLatch(1);
        var done = new CountDownLatch(1);
        var worker = CompletableFuture.supplyAsync(() -> index.tryExclusive(() -> {
            entered.countDown();
            try { if (!done.await(60,TimeUnit.SECONDS)) throw new IllegalStateException(); }
            catch (InterruptedException e) { throw new RuntimeException(e); }
        }));
        try {
            assertThat(entered.await(30,TimeUnit.SECONDS)).isTrue();
            assertThat(index.tryExclusive(() -> { throw new AssertionError("Two owners"); })).isFalse();
        } finally { done.countDown(); }
        assertThat(worker.get(10,TimeUnit.SECONDS)).isTrue();
        assertThat(index.tryExclusive(() -> {})).isTrue();
    }
    @Test void failedVersionLeavesCommittedKeywordsAndNoPartialVectorSwitch() {
        var corpus = Documents.from(products); index.publishKeywords(corpus);
        var v = new SearchIndex.Version(corpus.revision(),"test:v1","digest");
        var rows = corpus.documents().stream().map(d -> new IndexWriter.VectorRow(d.id(),new float[]{1,0})).toList();
        index.publishVectors(v,rows);
        assertThat(index.nearest(v,new float[]{1,0},2)).extracting(SearchIndex.Hit::productId).containsExactly("PRD-001","PRD-002");
        var next = new SearchIndex.Version(corpus.revision(),"test:v2","digest2");
        assertThatThrownBy(() -> index.publishVectors(next,rows.subList(0,2))).isInstanceOf(IllegalStateException.class);
        assertThat(index.active()).contains(v); assertThat(index.nearest(next,new float[]{1,0},3)).isEmpty();
        assertThat(index.keyword(corpus.revision(),Set.of("coffee"),3)).extracting(SearchIndex.Hit::productId).containsExactly("PRD-005");
        index.publishVectors(next,rows);
        assertThat(index.active()).contains(next); assertThat(index.nearest(v,new float[]{1,0},3)).isEmpty();
    }

    @Test @EnabledIfEnvironmentVariable(named="EVAL_OLLAMA_URL",matches=".+")
    void realPinnedModelPassesThreeTopThreesComparedWithKeywordFallback() {
        var gateway = new OllamaEmbeddings(RestClient.builder(),new SimpleMeterRegistry(),System.getenv("EVAL_OLLAMA_URL"),
                "nomic-embed-text:v1.5","",Duration.ofSeconds(2),Duration.ofSeconds(30),Duration.ofSeconds(120),2,Duration.ZERO);
        new RebuildIndex(catalog,gateway,index,index).run();
        var semantic = new Search(catalog,index,gateway);
        var outage = mock(EmbeddingGateway.class); when(outage.model()).thenReturn(gateway.model());
        when(outage.digest()).thenThrow(new EmbeddingGateway.Unavailable());
        var keyword = new Search(catalog,index,outage);
        for (var c : List.of(
                Map.entry("wireless listening for commuting",Set.of("PRD-001")),
                Map.entry("gift for someone who runs",Set.of("PRD-004","PRD-008")),
                Map.entry("morning coffee ritual",Set.of("PRD-005")))) {
            var actual = semantic.execute(c.getKey(),3);
            var baseline = keyword.execute(c.getKey(),3);
            assertThat(actual.searchMode()).isEqualTo(Search.Mode.SEMANTIC);
            assertThat(baseline.searchMode()).isEqualTo(Search.Mode.KEYWORD_FALLBACK);
            var ids = actual.results().stream().map(Search.Result::productId).toList();
            System.out.printf("eval expected=%s semantic=%s keyword=%s%n",c.getValue(),ids,
                    baseline.results().stream().map(Search.Result::productId).toList());
            assertThat(ids).hasSize(3).containsAnyElementsOf(c.getValue());
        }
    }
}
