package io.shopstream.commerce.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.cfg.*;
import com.fasterxml.jackson.databind.type.LogicalType;
import io.micrometer.common.KeyValues;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.*;
import org.springframework.http.server.observation.*;

@Configuration(proxyBeanMethods = false)
class HttpConfiguration {
    @Bean Jackson2ObjectMapperBuilderCustomizer strictRequests() {
        return builder -> builder.featuresToEnable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                        DeserializationFeature.FAIL_ON_TRAILING_TOKENS, JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .featuresToDisable(DeserializationFeature.ACCEPT_FLOAT_AS_INT, MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .postConfigurer(mapper -> {
                    var text = mapper.coercionConfigFor(LogicalType.Textual);
                    for (var shape : new CoercionInputShape[]{CoercionInputShape.Integer, CoercionInputShape.Float, CoercionInputShape.Boolean})
                        text.setCoercion(shape, CoercionAction.Fail);
                });
    }

    @Bean ServerRequestObservationConvention safeHttpObservation() {
        return new RouteOnlyObservation();
    }
}

class RouteOnlyObservation extends DefaultServerRequestObservationConvention {
    @Override public KeyValues getHighCardinalityKeyValues(ServerRequestObservationContext context) {
        // Keep the route template, never the raw URL, query, email or order number.
        return KeyValues.empty();
    }
}
