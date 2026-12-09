package com.shopstream.discovery.adapter;

import com.shopstream.discovery.application.*;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class IndexJob {
    private static final Logger log = LoggerFactory.getLogger(IndexJob.class);
    private final RebuildIndex rebuild;
    private final MeterRegistry meters;
    private final AtomicInteger ready;
    public IndexJob(RebuildIndex rebuild, MeterRegistry meters) {
        this.rebuild = rebuild;
        this.meters = meters;
        ready = meters.gauge("discovery.index.ready",new AtomicInteger());
    }
    @Scheduled(initialDelayString="${discovery.index.initial-delay}",fixedDelayString="${discovery.index.refresh}")
    public void refresh() {
        try { rebuild.run(); }
        catch (RuntimeException e) {
            String reason = e instanceof Catalog.Unavailable ? "commerce" :
                    e instanceof EmbeddingGateway.Unavailable ? "embedding" : "index";
            meters.counter("discovery.index.failures","dependency",reason).increment();
            log.atWarn().addKeyValue("dependency",reason).log("Index refresh deferred");
        } finally {
            try { ready.set(rebuild.reader().active().filter(v -> v.model().equals(rebuild.gateway().model())).isPresent() ? 1 : 0); }
            catch (RuntimeException e) { ready.set(0); }
        }
    }
}
