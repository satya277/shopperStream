package com.shopstream.discovery.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
@Profile("dev")
class DevelopmentCors implements WebMvcConfigurer {
    @Override public void addCorsMappings(CorsRegistry registry) {
        for (String resource : new String[]{"/products/**", "/search/**"})
            registry.addMapping(resource)
                    .allowedOrigins("http://localhost:5173","http://127.0.0.1:5173")
                    .allowedMethods("GET","POST").allowedHeaders("Content-Type","traceparent");
    }
}
