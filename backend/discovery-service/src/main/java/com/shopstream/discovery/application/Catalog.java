package com.shopstream.discovery.application;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** Commerce is the sole source of display and availability data. */
public interface Catalog {
    List<Product> list(String category);
    Optional<Product> byId(String id);

    record Product(String id, String sku, String name, String shortDescription, String description,
                   String category, BigDecimal price, int stockLevel, List<String> tags, String status) {
        public Product { tags = tags == null ? List.of() : List.copyOf(tags); }
        // Sold-out products are still published by Commerce. Keep them discoverable;
        // crossing zero stock changes the live badge, not the document embedding.
        public boolean published() { return "ACTIVE".equals(status) || "OUT_OF_STOCK".equals(status); }
    }

    final class Unavailable extends RuntimeException {}
}
