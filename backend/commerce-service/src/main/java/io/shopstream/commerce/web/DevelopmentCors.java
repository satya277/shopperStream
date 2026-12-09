package io.shopstream.commerce.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Optional for direct local API clients; normal shopping uses the same-origin edge. */
@Configuration(proxyBeanMethods = false)
@Profile("dev")
class DevelopmentCors implements WebMvcConfigurer {
    @Override public void addCorsMappings(CorsRegistry registry) {
        for (String resource : new String[]{"/products/**", "/orders/**"})
            registry.addMapping(resource)
                    .allowedOrigins("http://localhost:5173","http://127.0.0.1:5173",
                            "http://localhost:5174","http://127.0.0.1:5174")
                    .allowedMethods("GET","POST").allowedHeaders("Content-Type","Idempotency-Key","traceparent");
    }
}
