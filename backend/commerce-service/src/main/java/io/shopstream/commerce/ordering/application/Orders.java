package io.shopstream.commerce.ordering.application;

import io.shopstream.commerce.shared.Failure;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Supplier;
import java.util.regex.Pattern;

public final class Orders {
    public record Line(String productId, String productName, int quantity, BigDecimal unitPrice) {}
    public record Order(String orderNumber, String customerEmail, String status, BigDecimal subtotal,
                        Instant createdAt, List<Line> lines) {
        public Order { lines = List.copyOf(lines); }
    }
    public record Stored(String fingerprint, Order order) {}
    public record Result(Order order, boolean replay) {}
    public interface Inventory { Line reserve(String id, int quantity); }
    public interface Transactions { Result write(Supplier<Result> action); }
    public interface Store {
        Optional<Stored> lockKeyAndFind(String key);
        String nextOrderNumber();
        void save(String key, String fingerprint, Order order);
        Optional<Order> find(String number, String email);
        List<Order> history(String email);
    }

    private static final Pattern KEY = Pattern.compile("[!-~]{1,128}");
    private final Inventory inventory;
    private final Store store;
    private final Transactions transactions;
    private final Clock clock;

    public Orders(Inventory inventory, Store store, Transactions transactions, Clock clock) {
        this.inventory = inventory;
        this.store = store;
        this.transactions = transactions;
        this.clock = clock;
    }

    public Result place(String key, Cart cart) {
        if (key == null || !KEY.matcher(key).matches()) throw Failure.invalid();
        String fingerprint = cart.fingerprint();
        return transactions.write(() -> {
            var stored = store.lockKeyAndFind(key);
            if (stored.isPresent()) {
                if (!stored.get().fingerprint().equals(fingerprint)) throw new Failure(Failure.Reason.IDEMPOTENCY_CONFLICT);
                return new Result(stored.get().order(), true);
            }
            var lines = cart.quantities().entrySet().stream()
                    .map(e -> inventory.reserve(e.getKey(), e.getValue())).toList();
            var subtotal = lines.stream().map(l -> l.unitPrice().multiply(BigDecimal.valueOf(l.quantity())))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            var order = new Order(store.nextOrderNumber(), cart.email(), "PLACED", subtotal,
                    clock.instant().truncatedTo(ChronoUnit.MICROS), lines);
            store.save(key, fingerprint, order);
            return new Result(order, false);
        });
    }

    public Order detail(String number, String email) {
        return store.find(number, Cart.canonicalEmail(email)).orElseThrow(() -> new Failure(Failure.Reason.ORDER_NOT_FOUND));
    }

    public List<Order> history(String email) { return store.history(Cart.canonicalEmail(email)); }
}
