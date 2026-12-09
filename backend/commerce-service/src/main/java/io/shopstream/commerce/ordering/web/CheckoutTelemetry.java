package io.shopstream.commerce.ordering.web;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.shopstream.commerce.ordering.application.Orders;
import io.shopstream.commerce.shared.Failure;
import java.util.function.Supplier;
import org.slf4j.*;
import org.springframework.stereotype.Component;

@Component
class CheckoutTelemetry {
    private static final Logger LOG = LoggerFactory.getLogger("commerce.events");
    private final MeterRegistry meters;
    private final ObservationRegistry observations;
    CheckoutTelemetry(MeterRegistry meters, ObservationRegistry observations) {
        this.meters = meters;
        this.observations = observations;
    }

    Orders.Result observe(Supplier<Orders.Result> action) {
        var observation = Observation.start("commerce.checkout", observations);
        try (var scope = observation.openScope()) {
            try {
                var result = action.get(); // transaction committed before success is recorded
                finish(observation, result.replay() ? "replay" : "placed");
                return result;
            } catch (Failure expected) {
                finish(observation, switch (expected.reason()) {
                    case INSUFFICIENT_STOCK -> "stock_conflict";
                    case IDEMPOTENCY_CONFLICT -> "key_conflict";
                    case PRODUCT_NOT_FOUND -> "product_not_found";
                    default -> "invalid";
                });
                throw expected;
            } catch (RuntimeException unexpected) {
                observation.error(new IllegalStateException("Checkout failed."));
                finish(observation, "unexpected_failure");
                throw unexpected;
            }
        } finally {
            observation.stop();
        }
    }

    private void finish(Observation observation, String outcome) {
        observation.lowCardinalityKeyValue("outcome", outcome);
        meters.counter("commerce.checkout.attempts", "outcome", outcome).increment();
        LOG.info("checkout.{}", outcome);
    }
}
