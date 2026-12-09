package io.shopstream.commerce;

import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class CommerceApplication {
    public static void main(String[] args) {
        var events = LoggerFactory.getLogger("commerce.events");
        try {
            SpringApplication.run(CommerceApplication.class, args);
            events.info("service.ready");
        } catch (RuntimeException failed) {
            // Startup exceptions can contain driver connection details. Keep diagnostics bounded.
            events.error("service.startup_failed");
            System.exit(1);
        }
    }
}
