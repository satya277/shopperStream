package com.shopstream.discovery.application;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

public record Search(Catalog catalog, SearchIndex index, EmbeddingGateway gateway) {
    static final double MIN_SEMANTIC_SCORE = 0.64;
    static final double MAX_SEMANTIC_SCORE_GAP = 0.04;
    public enum Mode { SEMANTIC, KEYWORD_FALLBACK }
    public record Result(String productId, String name, double score, BigDecimal price, String category, int stockLevel) {}
    public record Response(String query, Mode searchMode, List<Result> results) {}

    public Response execute(String query, int limit) {
        // One paginated live snapshot, not one HTTP call per hit. No price or stock cache.
        var products = catalog.list("");
        var corpus = Documents.from(products);
        var live = products.stream().filter(Catalog.Product::published)
                .collect(Collectors.toMap(Catalog.Product::id, Function.identity()));
        var documents = corpus.documents().stream()
                .collect(Collectors.toMap(Documents.Document::id, Function.identity()));
        var categories = requestedCategories(query);
        try {
            var version = index.active().filter(v -> v.corpus().equals(corpus.revision()) && v.model().equals(gateway.model()));
            if (version.isPresent() && gateway.digest().equals(version.get().digest())) {
                var hits = index.nearest(version.get(), gateway.query(query), Math.max(limit, products.size()));
                // A concurrent version swap can invalidate this snapshot during the model call.
                if (!hits.isEmpty()) {
                    var relevant = relevantSemanticHits(query, hits, live, documents, categories);
                    return response(query, Mode.SEMANTIC, relevant, live, categories, limit);
                }
            }
        } catch (EmbeddingGateway.Unavailable | SearchIndex.Unavailable ignored) {
            // Either provider may fail independently. The live catalog is still usable.
        }
        var terms = Documents.terms(query);
        List<SearchIndex.Hit> hits;
        try { hits = index.keyword(corpus.revision(), terms, Math.max(limit, products.size())); }
        catch (SearchIndex.Unavailable e) { hits = List.of(); }
        if (hits.isEmpty() && !terms.isEmpty()) {
            hits = corpus.documents().stream().map(d -> new SearchIndex.Hit(d.id(),
                        terms.stream().filter(d.terms()::contains).count() / (double) terms.size()))
                    .filter(h -> h.score() > 0)
                    .sorted(Comparator.comparingDouble(SearchIndex.Hit::score).reversed().thenComparing(SearchIndex.Hit::productId))
                    .limit(Math.max(limit, products.size())).toList();
        }
        return response(query, Mode.KEYWORD_FALLBACK, hits, live, categories, limit);
    }

    private static List<SearchIndex.Hit> relevantSemanticHits(String query, List<SearchIndex.Hit> hits,
                                                               Map<String,Catalog.Product> live,
                                                               Map<String,Documents.Document> documents,
                                                               Set<String> categories) {
        var candidates = hits.stream()
                .filter(hit -> hit.score() >= MIN_SEMANTIC_SCORE)
                .filter(hit -> {
                    var product = live.get(hit.productId());
                    return product != null && (categories.isEmpty() || categories.contains(product.category()));
                }).toList();
        if (candidates.isEmpty() || !categories.isEmpty())
            return candidates;

        var minimumRelativeScore = candidates.stream().mapToDouble(SearchIndex.Hit::score).max().orElseThrow()
                - MAX_SEMANTIC_SCORE_GAP;
        var queryTerms = Documents.terms(query);
        return candidates.stream().filter(hit -> {
            var document = documents.get(hit.productId());
            return hit.score() >= minimumRelativeScore
                    || document != null && !Collections.disjoint(queryTerms, document.terms());
        }).toList();
    }

    private static Set<String> requestedCategories(String query) {
        var terms = new HashSet<>(Arrays.asList(query.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")));
        var categories = new HashSet<String>();
        if (!Collections.disjoint(terms, Set.of("apparel","clothing","clothes","outfit","outfits","garment","garments")))
            categories.add("APPAREL");
        if (!Collections.disjoint(terms, Set.of("electronic","electronics","gadget","gadgets","tech")))
            categories.add("ELECTRONICS");
        if (!Collections.disjoint(terms, Set.of("home","homeware","household","kitchen","kitchenware","decor")))
            categories.add("HOME");
        var drinkware = !Collections.disjoint(terms, Set.of("cup","cups","mug","mugs","tumbler","tumblers",
                "glass","glasses","glassware","drinkware","bottle","bottles","flask","flasks","thermos","vessel","vessels"))
                || terms.contains("drink") && !Collections.disjoint(terms, Set.of("in","into","from"));
        if (drinkware)
            categories.add("DRINKWARE");
        else if (!Collections.disjoint(terms, Set.of("drink","drinks","beverage","beverages","refreshment","refreshments",
                "water","tea","juice","soda","kombucha")))
            categories.add("BEVERAGES");
        if (!Collections.disjoint(terms, Set.of("perfume","perfumes","fragrance","fragrances","cologne")))
            categories.add("BEAUTY");
        return categories;
    }

    private static Response response(String query, Mode mode, List<SearchIndex.Hit> hits,
                                     Map<String,Catalog.Product> live, Set<String> categories, int limit) {
        var results = hits.stream().filter(h -> live.containsKey(h.productId()))
                .map(h -> Map.entry(h, live.get(h.productId())))
                .filter(entry -> categories.isEmpty() || categories.contains(entry.getValue().category()))
                .limit(limit)
                .map(entry -> {
                    var h = entry.getKey();
                    var p = entry.getValue();
                    return new Result(p.id(), p.name(), h.score(), p.price(), p.category(), p.stockLevel());
                }).toList();
        return new Response(query, mode, results);
    }
}
