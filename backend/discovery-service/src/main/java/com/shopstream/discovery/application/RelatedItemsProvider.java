package com.shopstream.discovery.application;

import java.util.List;

public interface RelatedItemsProvider {
    String type();
    List<Related.Item> recommend(Catalog.Product source, List<Catalog.Product> candidates);
}
