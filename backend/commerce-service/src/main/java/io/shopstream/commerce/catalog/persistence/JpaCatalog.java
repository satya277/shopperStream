package io.shopstream.commerce.catalog.persistence;

import io.shopstream.commerce.catalog.application.Catalog;
import io.shopstream.commerce.shared.Failure;
import jakarta.persistence.*;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

@Repository
class JpaCatalog implements Catalog.Reader, Catalog.Reservations {
    private static final String FILTER = """
            from ProductRow p where p.status = 'ACTIVE'
            and (:category = '' or lower(p.category) = lower(:category))
            and (:q = '' or locate(lower(:q), lower(p.name)) > 0 or locate(lower(:q), lower(p.tags)) > 0)
            """;
    private final EntityManager em;
    JpaCatalog(EntityManager em) { this.em = em; }

    @Override @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Catalog.Page search(int page, int size, String query, String category) {
        long count = em.createQuery("select count(p) " + FILTER, Long.class)
                .setParameter("category", category).setParameter("q", query).getSingleResult();
        var products = em.createQuery("select p " + FILTER + " order by p.id", ProductRow.class)
                .setParameter("category", category).setParameter("q", query)
                .setFirstResult(page * size).setMaxResults(size).getResultList()
                .stream().map(ProductRow::view).toList();
        return new Catalog.Page(products, page, size, count, (count + size - 1) / size);
    }

    @Override @Transactional(readOnly = true)
    public Optional<Catalog.Product> findActive(String id) {
        return Optional.ofNullable(em.find(ProductRow.class, id))
                .filter(p -> p.status.equals("ACTIVE")).map(ProductRow::view);
    }

    @Override @Transactional(propagation = Propagation.MANDATORY)
    public Catalog.Product reserve(String productId, int quantity) {
        var product = em.find(ProductRow.class, productId, LockModeType.PESSIMISTIC_WRITE);
        if (product == null || !product.status.equals("ACTIVE"))
            throw new Failure(Failure.Reason.PRODUCT_NOT_FOUND);
        if (quantity <= 0) throw Failure.invalid();
        if (product.stockLevel < quantity) throw new Failure(Failure.Reason.INSUFFICIENT_STOCK);
        product.stockLevel -= quantity;
        return product.view();
    }
}
