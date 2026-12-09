package io.shopstream.commerce.shared;

/** Fixed, client-safe reasons. Never attach rejected values or database messages. */
public final class Failure extends RuntimeException {
    public enum Reason {
        INVALID_REQUEST("The request is invalid."),
        PRODUCT_NOT_FOUND("Product not found."),
        ORDER_NOT_FOUND("Order not found."),
        INSUFFICIENT_STOCK("Not enough stock is available."),
        IDEMPOTENCY_CONFLICT("This key was already used for a different order.");

        private final String message;
        Reason(String message) { this.message = message; }
    }

    private final Reason reason;
    public Failure(Reason reason) {
        super(reason.message);
        this.reason = reason;
    }
    public Reason reason() { return reason; }
    public static Failure invalid() { return new Failure(Reason.INVALID_REQUEST); }
}
