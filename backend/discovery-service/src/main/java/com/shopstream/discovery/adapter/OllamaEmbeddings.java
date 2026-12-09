package com.shopstream.discovery.adapter;

import com.shopstream.discovery.application.EmbeddingGateway;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;

@Component
public class OllamaEmbeddings implements EmbeddingGateway {
    private static final String NOMIC_TAG = "nomic-embed-text:v1.5";
    private static final String NOMIC_DIGEST = "0a109f422b47e3a30ba2b10eca18548e944e8a23073ee3f3e947efcf3c45e59f";
    private final String model, expected;
    private final RestClient online, batch;
    private final MeterRegistry meters;
    private final Semaphore permits;
    private final Duration cooldown;
    private final AtomicLong lastFailure = new AtomicLong(Long.MIN_VALUE);

    public OllamaEmbeddings(RestClient.Builder builder, MeterRegistry meters,
            @Value("${discovery.ollama.url}") String url, @Value("${discovery.ollama.model}") String model,
            @Value("${discovery.ollama.digest}") String expected, @Value("${discovery.http.connect}") Duration connect,
            @Value("${discovery.ollama.query-read}") Duration queryRead, @Value("${discovery.ollama.batch-read}") Duration batchRead,
            @Value("${discovery.ollama.max-concurrent}") int concurrency, @Value("${discovery.ollama.cooldown}") Duration cooldown) {
        this.online = HttpClients.create(builder, url, connect, queryRead);
        this.batch = HttpClients.create(builder, url, connect, batchRead);
        this.model = model;
        this.expected = expected.isBlank() && NOMIC_TAG.equals(model) ? NOMIC_DIGEST : expected;
        this.meters = meters;
        this.permits = new Semaphore(concurrency);
        this.cooldown = cooldown;
    }
    record Tag(String name, String digest) {}
    record Tags(List<Tag> models) {}
    record Body(String model, List<String> input, boolean truncate) {}
    record Reply(String model, List<float[]> embeddings) {}
    public String model() { return model; }
    public void prepare() {
        // The slow lane is owned by the index job. Short shopper deadlines must not
        // repeatedly cancel a cold start or keep the background recovery circuit open.
        call("warmup", () -> {
            var running = batch.get().uri("/api/ps").retrieve().body(Tags.class);
            if (running == null || running.models() == null) throw new Unavailable();
            if (running.models().stream().noneMatch(t -> t != null && model.equals(t.name()))) {
                var reply = batch.post().uri("/api/embed").body(new Body(model, List.of("search_query: catalog"), false))
                        .retrieve().body(Reply.class);
                if (reply == null || !model.equals(reply.model()) || reply.embeddings() == null
                        || reply.embeddings().size() != 1) throw new Unavailable();
                EmbeddingGateway.validate(reply.embeddings().get(0));
            }
            lastFailure.set(Long.MIN_VALUE);
            return true;
        });
    }
    public String digest() {
        return call("identity", () -> {
            var tags = online.get().uri("/api/tags").retrieve().body(Tags.class);
            if (tags == null || tags.models() == null) throw new Unavailable();
            return tags.models().stream().filter(t -> t != null && model.equals(t.name())).map(Tag::digest)
                    .filter(d -> d != null && d.matches("[0-9a-f]{64}") && (expected.isBlank() || expected.equals(d)))
                    .findFirst().orElseThrow(Unavailable::new);
        });
    }
    public List<float[]> documents(List<String> texts) {
        if (texts.isEmpty()) return List.of();
        return embed(batch, "document", texts.stream().map(t -> "search_document: " + t).toList());
    }
    public float[] query(String text) {
        return embed(online, "query", List.of("search_query: " + text)).get(0);
    }
    private List<float[]> embed(RestClient client, String operation, List<String> input) {
        return call(operation, () -> {
            var reply = client.post().uri("/api/embed").body(new Body(model, input, false)).retrieve().body(Reply.class);
            if (reply == null || !model.equals(reply.model()) || reply.embeddings() == null
                    || reply.embeddings().size() != input.size()) throw new Unavailable();
            reply.embeddings().forEach(EmbeddingGateway::validate);
            return reply.embeddings();
        });
    }
    private <T> T call(String operation, Supplier<T> request) {
        long last = lastFailure.get();
        if ((!operation.equals("warmup") && last != Long.MIN_VALUE && System.nanoTime() - last < cooldown.toNanos()) || !permits.tryAcquire()) {
            meters.counter("discovery.embedding.shortcircuits", "operation", operation).increment();
            throw new Unavailable();
        }
        try { return request.get(); }
        catch (RestClientException | Unavailable e) {
            lastFailure.set(System.nanoTime());
            meters.counter("discovery.embedding.failures", "operation", operation).increment();
            throw new Unavailable();
        } finally { permits.release(); }
    }
}
