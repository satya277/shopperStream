package com.shopstream.discovery.application;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class Related {
    public record Item(String productId, String name, BigDecimal price, String category, int stockLevel, String reason) {}
    public record Response(String type, List<Item> results) {}
    public static final class UnknownProduct extends RuntimeException {}
    public static final class UnknownStrategy extends RuntimeException {}
    private final Map<String, RelatedItemsProvider> providers;
    private final Catalog catalog;
    public Related(Catalog catalog, List<RelatedItemsProvider> providers) {
        this.catalog = catalog;
        this.providers = providers.stream().collect(Collectors.toMap(RelatedItemsProvider::type, Function.identity()));
    }
    public Response execute(String id, String type) {
        var provider = providers.get(type);
        if (provider == null) throw new UnknownStrategy();
        var source = catalog.byId(id).filter(Catalog.Product::published).orElseThrow(UnknownProduct::new);
        return new Response(type, provider.recommend(source, catalog.list(source.category())));
    }
}
