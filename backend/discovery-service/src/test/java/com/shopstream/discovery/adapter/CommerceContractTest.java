package com.shopstream.discovery.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopstream.discovery.application.Catalog;
import com.sun.net.httpserver.*;
import java.io.IOException;
import java.net.*;
import java.time.Duration;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.*;

class CommerceContractTest {
    final ObjectMapper json = new ObjectMapper();
    HttpServer server;
    CommerceCatalog catalog;
    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0);
        server.start();
        var d = Duration.ofSeconds(15);
        catalog = new CommerceCatalog(RestClient.builder(),"http://localhost:"+server.getAddress().getPort(),d,d,2,d,10);
    }
    @AfterEach void stop() { server.stop(0); }
    Map<String,Object> item(int id) {
        return Map.of("id","PRD-"+id,"sku","SKU-"+id,"name","Carafe","shortDescription","Pour over",
                "description","Coffee","category","HOME","price",12.50,"stockLevel",3,"tags",List.of("coffee"),"status","ACTIVE");
    }
    void reply(HttpExchange e,Object body) throws IOException {
        var bytes = json.writeValueAsBytes(body);
        e.getResponseHeaders().set("Content-Type","application/json");
        e.sendResponseHeaders(200,bytes.length); e.getResponseBody().write(bytes); e.close();
    }
    @Test void consumesCanonicalPagesAndDetailWithoutSiblingImports() {
        server.createContext("/products",e -> {
            if (e.getRequestURI().getPath().equals("/products/PRD-1")) { reply(e,item(1)); return; }
            String q = e.getRequestURI().getQuery();
            if (!q.matches("page=[01]&size=20&q=&category=HOME")) { e.sendResponseHeaders(400,-1); e.close(); return; }
            int page = q.startsWith("page=0") ? 0 : 1;
            reply(e, Map.of("page",page,"size",20,"totalElements",21,"totalPages",2,
                    "content",IntStream.range(page*20,Math.min(21,(page+1)*20)).mapToObj(this::item).toList()));
        });
        assertThat(catalog.list("HOME")).hasSize(21).extracting(Catalog.Product::id).doesNotHaveDuplicates();
        assertThat(catalog.byId("PRD-1").orElseThrow().price()).isEqualByComparingTo("12.5");
    }
    @Test void partialPageCannotPublishOrBeMistakenForEmptyCatalog() {
        server.createContext("/products",e -> reply(e,Map.of("page",0,"size",20,"totalElements",10,"totalPages",1,"content",List.of())));
        assertThatThrownBy(() -> catalog.list("")).isInstanceOf(Catalog.Unavailable.class);
    }
}
