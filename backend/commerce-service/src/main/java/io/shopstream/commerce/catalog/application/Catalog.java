package io.shopstream.commerce.catalog.application;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import io.shopstream.commerce.shared.Failure;

public final class Catalog {
    public record Product(String id, String sku, String name, String shortDescription, String description,
                          String category, BigDecimal price, int stockLevel, List<String> tags, String status) {}
    public record Page(List<Product> content, int page, int size, long totalElements, long totalPages) {}

    public interface Reader {
        Page search(int page, int size, String query, String category);
        Optional<Product> findActive(String id);
    }

    /** Caller owns the transaction; implementations lock before checking/decrementing. */
    public interface Reservations {
        Product reserve(String productId, int quantity);
    }

    private final Reader reader;
    public Catalog(Reader reader) { this.reader = reader; }

    public Page search(int page, int size, String q, String category) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE
                || q.length() > 200 || category.length() > 64 || q.indexOf(0) >= 0 || category.indexOf(0) >= 0)
            throw Failure.invalid();
        return reader.search(page, size, q.strip(), category.strip());
    }

    public Product detail(String id) {
        return reader.findActive(id).orElseThrow(() -> new Failure(Failure.Reason.PRODUCT_NOT_FOUND));
    }
}
