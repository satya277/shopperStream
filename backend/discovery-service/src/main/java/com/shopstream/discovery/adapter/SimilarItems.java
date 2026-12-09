package com.shopstream.discovery.adapter;

import com.shopstream.discovery.application.*;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class SimilarItems implements RelatedItemsProvider {
    public String type() { return "SIMILAR"; }
    public List<Related.Item> recommend(Catalog.Product source, List<Catalog.Product> candidates) {
        var sourceTags = new HashSet<>(source.tags());
        var seen = new HashSet<String>();
        return candidates.stream().filter(Catalog.Product::published)
                .filter(p -> p.category().equals(source.category()) && !p.id().equals(source.id()) && seen.add(p.id()))
                .sorted(Comparator.<Catalog.Product>comparingLong(p -> p.tags().stream().distinct().filter(sourceTags::contains).count())
                        .reversed().thenComparing(Catalog.Product::id))
                .limit(6).map(p -> new Related.Item(p.id(), p.name(), p.price(), p.category(), p.stockLevel(),
                        "Also in " + source.category() + p.tags().stream().filter(sourceTags::contains).sorted()
                                .findFirst().map(t -> "; shares tag: " + t).orElse(""))).toList();
    }
}
