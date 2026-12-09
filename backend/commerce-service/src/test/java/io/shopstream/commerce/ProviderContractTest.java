package io.shopstream.commerce;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import static org.assertj.core.api.Assertions.*;

class ProviderContractTest {
    @Test void documentHasUniqueKeysAndAllReferencesResolve() throws Exception {
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        var yaml = new Yaml(new SafeConstructor(options));
        JsonNode contract = new ObjectMapper().valueToTree(yaml.load(Files.readString(Path.of("openapi.yaml"))));
        assertThat(contract.path("paths").properties()).extracting(Map.Entry::getKey)
                .containsExactlyInAnyOrder("/products", "/products/{id}", "/orders", "/orders/{orderNumber}");
        assertThat(contract.at("/paths/~1orders/post/parameters/0/name").textValue()).isEqualTo("Idempotency-Key");
        assertThat(contract.at("/components/schemas/Order/properties/subtotal/type").textValue()).isEqualTo("number");
        assertThat(contract.at("/components/schemas/Product/properties/price/type").textValue()).isEqualTo("number");
        assertThat(contract.findValuesAsText("$ref")).isNotEmpty().allSatisfy(ref -> {
            assertThat(ref).startsWith("#/");
            assertThat(contract.at(ref.substring(1)).isMissingNode()).as(ref).isFalse();
        });
    }
}
