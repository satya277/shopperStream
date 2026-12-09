package com.shopstream.discovery.web;

import com.shopstream.discovery.application.*;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class Errors {
    public record Error(String code,String message) {}
    private static final Logger log = LoggerFactory.getLogger(Errors.class);
    private final MeterRegistry meters;
    public Errors(MeterRegistry meters) { this.meters = meters; }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class,Related.UnknownStrategy.class})
    ResponseEntity<Error> invalid() { return error(400,"INVALID_REQUEST","Check the request fields and recommendation type."); }
    @ExceptionHandler(Related.UnknownProduct.class)
    ResponseEntity<Error> missing() { return error(404,"PRODUCT_NOT_FOUND","Product not found."); }
    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<Error> route() { return error(404,"NOT_FOUND","Endpoint not found."); }
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<Error> method() { return error(405,"METHOD_NOT_ALLOWED","Unsupported HTTP method."); }
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Error> media() { return error(415,"UNSUPPORTED_MEDIA_TYPE","Use application/json."); }
    @ExceptionHandler(Catalog.Unavailable.class)
    ResponseEntity<Error> unavailable() { return error(503,"CATALOG_UNAVAILABLE","Live catalog temporarily unavailable."); }
    @ExceptionHandler(Exception.class)
    ResponseEntity<Error> unexpected(Exception e) {
        meters.counter("discovery.unexpected.failures").increment();
        log.atError().addKeyValue("exception",e.getClass().getSimpleName()).log("Discovery request failed");
        return error(500,"INTERNAL_ERROR","Discovery request failed.");
    }
    private static ResponseEntity<Error> error(int status, String code, String message) {
        return ResponseEntity.status(status).body(new Error(code,message));
    }
}
