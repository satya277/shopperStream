package io.shopstream.commerce.catalog.persistence;

import io.shopstream.commerce.catalog.application.Catalog.Product;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.List;

@Entity
@Table(name = "products")
class ProductRow {
    @Id String id;
    String sku;
    String name;
    String shortDescription;
    String description;
    String category;
    BigDecimal price;
    int stockLevel;
    String tags;
    String status;

    Product view() {
        return new Product(id, sku, name, shortDescription, description, category, price, stockLevel,
                tags.isEmpty() ? List.of() : List.of(tags.split(",")), stockLevel == 0 ? "OUT_OF_STOCK" : status);
    }
}
