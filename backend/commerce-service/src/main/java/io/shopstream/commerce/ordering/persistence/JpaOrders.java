package io.shopstream.commerce.ordering.persistence;

import io.shopstream.commerce.ordering.application.Orders;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

@Repository
class JpaOrders implements Orders.Store {
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    JpaOrders(EntityManager em, JdbcTemplate jdbc) { this.em = em; this.jdbc = jdbc; }

    @Override @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Orders.Stored> lockKeyAndFind(String key) {
        // A missing order row cannot itself be locked. This transaction-scoped lock protects
        // first use across replicas. Hash collisions serialize unrelated keys, never replay them.
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {}, key);
        return em.createQuery("from OrderRow o where o.idempotencyKey = :key", OrderRow.class)
                .setParameter("key", key).getResultList().stream().findFirst()
                .map(o -> new Orders.Stored(o.fingerprint, o.view()));
    }

    @Override @Transactional(propagation = Propagation.MANDATORY)
    public String nextOrderNumber() {
        return "ORD-" + jdbc.queryForObject("select nextval('commerce_order_number')", Long.class);
    }

    @Override @Transactional(propagation = Propagation.MANDATORY)
    public void save(String key, String fingerprint, Orders.Order order) {
        em.persist(new OrderRow(key, fingerprint, order));
    }

    @Override @Transactional(readOnly = true)
    public Optional<Orders.Order> find(String number, String email) {
        return em.createQuery("from OrderRow o join fetch o.lines where o.orderNumber = :num and o.customerEmail = :email", OrderRow.class)
                .setParameter("num", number).setParameter("email", email).getResultList().stream()
                .findFirst().map(OrderRow::view);
    }

    @Override @Transactional(readOnly = true)
    public List<Orders.Order> history(String email) {
        return em.createQuery("from OrderRow o join fetch o.lines where o.customerEmail = :email order by o.createdAt desc, o.orderNumber", OrderRow.class)
                .setParameter("email", email).getResultList().stream().map(OrderRow::view).toList();
    }
}
