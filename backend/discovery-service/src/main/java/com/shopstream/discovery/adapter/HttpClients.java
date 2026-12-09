package com.shopstream.discovery.adapter;

import java.time.Duration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

final class HttpClients {
    private HttpClients() {}
    static RestClient create(RestClient.Builder builder, String url, Duration connect, Duration read) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connect);
        factory.setReadTimeout(read);
        // Keep Boot's observation registry and W3C tracing configured on this builder.
        return builder.clone().baseUrl(url).requestFactory(factory).build();
    }
}
