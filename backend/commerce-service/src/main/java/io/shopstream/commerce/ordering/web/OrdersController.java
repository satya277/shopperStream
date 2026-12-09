package io.shopstream.commerce.ordering.web;

import io.shopstream.commerce.ordering.application.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/orders")
class OrdersController {
    record Line(@NotBlank @Size(max = 64) String productId, @NotNull @Positive Integer quantity) {}
    record Request(@NotBlank @Email @Size(max = 254) String customerEmail,
                   @NotEmpty @Size(max = 100) List<@NotNull @Valid Line> lines) {}
    private final Orders orders;
    private final CheckoutTelemetry telemetry;
    OrdersController(Orders orders, CheckoutTelemetry telemetry) { this.orders = orders; this.telemetry = telemetry; }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Orders.Order> place(@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Request request) {
        var result = telemetry.observe(() -> orders.place(key, new Cart(request.customerEmail(), request.lines().stream()
                .map(l -> new Cart.Item(l.productId(), l.quantity())).toList())));
        return ResponseEntity.status(result.replay() ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore()).body(result.order());
    }

    @GetMapping("/{orderNumber}")
    ResponseEntity<Orders.Order> detail(@PathVariable String orderNumber,
                                        @RequestParam @NotBlank @Email @Size(max = 254) String customerEmail) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.detail(orderNumber, customerEmail));
    }

    @GetMapping
    ResponseEntity<List<Orders.Order>> history(@RequestParam @NotBlank @Email @Size(max = 254) String customerEmail) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.history(customerEmail));
    }
}
