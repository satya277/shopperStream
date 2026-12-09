package com.shopstream.discovery;

import com.shopstream.discovery.application.*;
import com.shopstream.discovery.web.*;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.*;

class ApiTest {
    final Search search = mock(Search.class);
    final Related related = mock(Related.class);
    final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    final MockMvc mvc = MockMvcBuilders.standaloneSetup(new DiscoveryController(search,related,meters))
            .setControllerAdvice(new Errors(meters)).build();
    @Test void canonicalSearchAndMetric() throws Exception {
        when(search.execute("gift",10)).thenReturn(new Search.Response("gift",Search.Mode.KEYWORD_FALLBACK,
                List.of(new Search.Result("PRD-1","Knife",.75,java.math.BigDecimal.TEN,"HOME",2))));
        mvc.perform(post("/search/semantic").contentType("application/json").content("{\"query\":\"gift\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.searchMode").value("KEYWORD_FALLBACK")).andExpect(jsonPath("$.results[0].stockLevel").value(2))
                .andExpect(jsonPath("$.results[0].productId").value("PRD-1")).andExpect(jsonPath("$.results[0].price").value(10));
        assertThat(meters.timer("discovery.search.latency","mode","KEYWORD_FALLBACK").count()).isEqualTo(1);
    }
    @Test void emptySearchIsMeasuredWithoutQueryLabels() throws Exception {
        when(search.execute("toy automobile",12))
                .thenReturn(new Search.Response("toy automobile",Search.Mode.SEMANTIC,List.of()));
        mvc.perform(post("/search/semantic").contentType("application/json")
                        .content("{\"query\":\"toy automobile\",\"limit\":12}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.searchMode").value("SEMANTIC"))
                .andExpect(jsonPath("$.results").isEmpty());
        assertThat(meters.counter("discovery.search.empty","mode","SEMANTIC").count()).isEqualTo(1);
        assertThat(meters.getMeters()).noneMatch(m -> m.getId().getTags().stream()
                .anyMatch(tag -> tag.getKey().equals("query")));
    }
    @Test void failedDependenciesAndValidationNeverLeakBodies() throws Exception {
        for (String invalid : List.of("{\"query\":\" \"}","{\"query\":\"x\",\"limit\":0}","{")) {
            mvc.perform(post("/search/semantic").contentType("application/json").content(invalid)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST")).andExpect(jsonPath("$.message").isString());
        }
        when(related.execute("PRD-0","SIMILAR")).thenThrow(new Related.UnknownProduct());
        mvc.perform(get("/products/PRD-0/related")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
        when(search.execute(any(),anyInt())).thenThrow(new Catalog.Unavailable());
        mvc.perform(post("/search/semantic").contentType("application/json").content("{\"query\":\"x\"}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("CATALOG_UNAVAILABLE"));
    }
}
