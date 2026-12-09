package com.shopstream.discovery;

import com.shopstream.discovery.application.*;
import java.util.List;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class DiscoveryApplication {
    public static void main(String[] args) { SpringApplication.run(DiscoveryApplication.class,args); }
    @Bean Search search(Catalog catalog, SearchIndex index, EmbeddingGateway gateway) { return new Search(catalog,index,gateway); }
    @Bean Related related(Catalog catalog, List<RelatedItemsProvider> providers) { return new Related(catalog,providers); }
    @Bean RebuildIndex rebuild(Catalog catalog, EmbeddingGateway gateway, SearchIndex reader, IndexWriter writer) {
        return new RebuildIndex(catalog,gateway,reader,writer);
    }
}
