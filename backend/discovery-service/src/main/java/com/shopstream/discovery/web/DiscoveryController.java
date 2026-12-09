package com.shopstream.discovery.web;

import com.shopstream.discovery.application.*;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class DiscoveryController {
    public record Request(@NotBlank @Size(max=500) String query, @Min(1) @Max(50) Integer limit) {}
    private final Search search;
    private final Related related;
    private final MeterRegistry meters;
    public DiscoveryController(Search search, Related related, MeterRegistry meters) {
        this.search = search; this.related = related; this.meters = meters;
    }
    @PostMapping("/search/semantic")
    public Search.Response search(@RequestBody @Valid Request request) {
        var timer = Timer.start(meters);
        String mode = "ERROR";
        try {
            var result = search.execute(request.query(), request.limit() == null ? 10 : request.limit());
            mode = result.searchMode().name();
            if (result.results().isEmpty()) meters.counter("discovery.search.empty","mode",mode).increment();
            return result;
        } finally { timer.stop(meters.timer("discovery.search.latency","mode",mode)); }
    }
    @GetMapping("/products/{id}/related")
    public Related.Response related(@PathVariable String id, @RequestParam(defaultValue="SIMILAR") String type) {
        return related.execute(id,type);
    }
}
