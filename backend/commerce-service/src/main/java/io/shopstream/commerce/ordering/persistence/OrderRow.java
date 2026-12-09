package io.shopstream.commerce.ordering.persistence;

import io.shopstream.commerce.ordering.application.Orders;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "purchase_orders")
class OrderRow {
    @Id String orderNumber;
    String customerEmail;
    String status;
    BigDecimal subtotal;
    Instant createdAt;
    String idempotencyKey;
    @JdbcTypeCode(SqlTypes.CHAR) @Column(length = 64) String fingerprint;
    @ElementCollection
    @CollectionTable(name = "order_lines", joinColumns = @JoinColumn(name = "order_number"))
    @OrderBy("productId")
    List<LineRow> lines = new ArrayList<>();

    protected OrderRow() {}
    OrderRow(String key, String fingerprint, Orders.Order order) {
        this.idempotencyKey = key;
        this.fingerprint = fingerprint;
        this.orderNumber = order.orderNumber();
        this.customerEmail = order.customerEmail();
        this.status = order.status();
        this.subtotal = order.subtotal();
        this.createdAt = order.createdAt();
        order.lines().forEach(l -> lines.add(new LineRow(l)));
    }

    Orders.Order view() {
        return new Orders.Order(orderNumber, customerEmail, status, subtotal, createdAt,
                lines.stream().map(LineRow::view).toList());
    }

    @Embeddable
    static class LineRow {
        String productId;
        String productName;
        int quantity;
        BigDecimal unitPrice;

        protected LineRow() {}
        LineRow(Orders.Line line) {
            productId = line.productId();
            productName = line.productName();
            quantity = line.quantity();
            unitPrice = line.unitPrice();
        }
        Orders.Line view() { return new Orders.Line(productId, productName, quantity, unitPrice); }
    }
}
