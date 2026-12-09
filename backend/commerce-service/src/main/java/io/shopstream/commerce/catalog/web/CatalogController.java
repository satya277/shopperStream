package io.shopstream.commerce.catalog.web;

import io.shopstream.commerce.catalog.application.Catalog;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/products")
class CatalogController {
    private final Catalog catalog;
    CatalogController(Catalog catalog) { this.catalog = catalog; }

    @GetMapping
    Catalog.Page list(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
                      @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String category) {
        return catalog.search(page, size, q, category);
    }

    @GetMapping("/{id}")
    Catalog.Product detail(@PathVariable String id) { return catalog.detail(id); }
}
