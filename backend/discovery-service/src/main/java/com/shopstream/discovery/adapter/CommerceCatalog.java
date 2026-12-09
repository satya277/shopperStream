package com.shopstream.discovery.adapter;

import com.shopstream.discovery.application.Catalog;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;

@Component
public class CommerceCatalog implements Catalog {
    private final RestClient client;
    private final Semaphore permits;
    private final Duration pageBudget;
    private final int maxPages;
    public CommerceCatalog(RestClient.Builder builder, @Value("${discovery.commerce.url}") String url,
            @Value("${discovery.http.connect}") Duration connect, @Value("${discovery.commerce.read}") Duration read,
            @Value("${discovery.commerce.max-concurrent}") int concurrency,
            @Value("${discovery.commerce.page-budget}") Duration pageBudget,
            @Value("${discovery.commerce.max-pages}") int maxPages) {
        this.client = HttpClients.create(builder, url, connect, read);
        this.permits = new Semaphore(concurrency);
        this.pageBudget = pageBudget;
        this.maxPages = maxPages;
    }
    record Page(List<Product> content, int page, int size, long totalElements, int totalPages) {}
    public List<Product> list(String category) {
        return bounded(() -> {
            long start = System.nanoTime();
            var products = new ArrayList<Product>();
            var seen = new HashSet<String>();
            long total = -1;
            for (int i = 0; i < maxPages; i++) {
                if (System.nanoTime() - start > pageBudget.toNanos()) throw new Unavailable();
                var p = client.get().uri("/products?page={p}&size=20&q=&category={c}", i, category)
                        .retrieve().body(Page.class);
                if (p == null || p.content() == null || p.page() != i || p.size() != 20 || p.content().size() > 20
                        || p.totalElements() < 0 || p.totalPages() != (p.totalElements() + 19) / 20
                        || p.totalPages() > maxPages || (total >= 0 && total != p.totalElements())) throw new Unavailable();
                total = p.totalElements();
                for (var item : p.content()) {
                    if (!valid(item) || !seen.add(item.id())) throw new Unavailable();
                    products.add(item);
                }
                if (i + 1 >= p.totalPages()) {
                    if (products.size() != total) throw new Unavailable();
                    return List.copyOf(products);
                }
            }
            throw new Unavailable();
        });
    }
    public Optional<Product> byId(String id) {
        return bounded(() -> {
            try {
                var p = client.get().uri("/products/{id}", id).retrieve().body(Product.class);
                if (!valid(p) || !id.equals(p.id())) throw new Unavailable();
                return Optional.of(p);
            } catch (HttpClientErrorException.NotFound e) { return Optional.empty(); }
        });
    }
    private static boolean valid(Product p) {
        return p != null && p.id() != null && p.name() != null && p.price() != null && p.category() != null
                && p.description() != null && p.status() != null;
    }
    private <T> T bounded(Supplier<T> request) {
        if (!permits.tryAcquire()) throw new Unavailable();
        try { return request.get(); }
        catch (RestClientException e) { throw new Unavailable(); }
        finally { permits.release(); }
    }
}
