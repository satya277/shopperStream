package io.shopstream.commerce.wiring;

import io.shopstream.commerce.catalog.application.Catalog;
import io.shopstream.commerce.ordering.application.Orders;
import java.time.Clock;
import org.springframework.context.annotation.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
class CommerceConfiguration {
    @Bean Catalog catalog(Catalog.Reader reader) { return new Catalog(reader); }

    @Bean Orders orders(Orders.Store store, Catalog.Reservations reservations, PlatformTransactionManager manager) {
        var tx = new TransactionTemplate(manager);
        // After a concurrent key holder commits, the subsequent lookup needs a fresh snapshot.
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(15);
        return new Orders((id, quantity) -> {
            var p = reservations.reserve(id, quantity);
            return new Orders.Line(p.id(), p.name(), quantity, p.price());
        }, store, action -> tx.execute(status -> action.get()), Clock.systemUTC());
    }
}
