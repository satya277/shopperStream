package com.shopstream.discovery.adapter;

import com.shopstream.discovery.application.EmbeddingGateway;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.*;

class GatewayContractTest {
    static HttpServer server;
    static final ObjectMapper json = new ObjectMapper();
    static final String digest = "f".repeat(64);
    static final AtomicBoolean sawQuery = new AtomicBoolean(), sawDocument = new AtomicBoolean();
    static final AtomicBoolean resident = new AtomicBoolean(), sawWarmup = new AtomicBoolean();
    static OllamaEmbeddings remote;
    @BeforeAll static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0);
        server.createContext("/api/ps", ex -> {
            var bytes = json.writeValueAsBytes(Map.of("models", resident.get() ? List.of(Map.of("name","test:v1","digest",digest)) : List.of()));
            ex.getResponseHeaders().set("Content-Type","application/json");
            ex.sendResponseHeaders(200,bytes.length); ex.getResponseBody().write(bytes); ex.close();
        });
        server.createContext("/api/tags", ex -> {
            var bytes = json.writeValueAsBytes(Map.of("models",List.of(Map.of("name","test:v1","digest",digest))));
            ex.getResponseHeaders().set("Content-Type","application/json");
            ex.sendResponseHeaders(200,bytes.length); ex.getResponseBody().write(bytes); ex.close();
        });
        server.createContext("/api/embed", ex -> {
            var body = json.readTree(ex.getRequestBody());
            var result = new ArrayList<float[]>();
            for (var input : body.get("input")) {
                if (input.asText().equals("search_query: catalog")) { sawWarmup.set(true); resident.set(true); }
                if (input.asText().startsWith("search_query: ")) sawQuery.set(true);
                else if (input.asText().startsWith("search_document: ")) sawDocument.set(true);
                else { ex.sendResponseHeaders(400,-1); ex.close(); return; }
                result.add(new float[]{1,0});
            }
            var bytes = json.writeValueAsBytes(Map.of("model","test:v1","embeddings",result));
            ex.getResponseHeaders().set("Content-Type","application/json");
            ex.sendResponseHeaders(200,bytes.length); ex.getResponseBody().write(bytes); ex.close();
        });
        server.start();
        remote = new OllamaEmbeddings(RestClient.builder(),new SimpleMeterRegistry(),"http://localhost:"+server.getAddress().getPort(),
                "test:v1",digest,Duration.ofSeconds(5),Duration.ofSeconds(15),Duration.ofSeconds(15),2,Duration.ZERO);
    }
    @AfterAll static void stop() { if (server != null) server.stop(0); }
    @Test void backgroundJobWarmsOnlyAfterColdStart() {
        resident.set(false); sawWarmup.set(false);
        remote.prepare();
        assertThat(sawWarmup).isTrue();
        sawWarmup.set(false);
        remote.prepare();
        assertThat(sawWarmup).isFalse();
    }
    static Stream<EmbeddingGateway> adapters() {
        return Stream.of(remote, new EmbeddingGateway() {
            public String model() { return "test:v1"; }
            public String digest() { return digest; }
            public List<float[]> documents(List<String> texts) { return texts.stream().map(t -> query(t)).toList(); }
            public float[] query(String text) { return new float[]{0,1}; }
        });
    }
    @ParameterizedTest @MethodSource("adapters")
    void interchangeableGatewayContract(EmbeddingGateway gateway) {
        assertThat(gateway.model()).isEqualTo("test:v1");
        assertThat(gateway.digest()).isEqualTo(digest);
        assertThat(gateway.documents(List.of())).isEmpty();
        var q = EmbeddingGateway.validate(gateway.query("word"));
        assertThat(gateway.documents(List.of("a","b"))).hasSize(2)
                .allSatisfy(v -> assertThat(EmbeddingGateway.validate(v)).hasSameSizeAs(q));
        if (gateway == remote) {
            assertThat(sawDocument).isTrue(); assertThat(sawQuery).isTrue();
        }
    }
}
