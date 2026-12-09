package io.shopstream.commerce.web;

import io.shopstream.commerce.shared.Failure;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
class ApiErrors {
    record Body(String code, String message) {}

    @ExceptionHandler(Failure.class)
    ResponseEntity<Body> failure(Failure failure) {
        int status = switch (failure.reason()) {
            case PRODUCT_NOT_FOUND, ORDER_NOT_FOUND -> 404;
            case IDEMPOTENCY_CONFLICT, INSUFFICIENT_STOCK -> 409;
            case INVALID_REQUEST -> 400;
        };
        return reply(status, failure.reason().name(), failure.getMessage());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Body> handle(Exception failure) {
        if (failure instanceof ErrorResponse e) return standard(e.getStatusCode().value());
        if (failure instanceof HttpMessageNotReadableException || failure instanceof TypeMismatchException
                || failure instanceof ConstraintViolationException) return standard(400);
        return standard(500);
    }

    static ResponseEntity<Body> standard(int status) {
        return switch (status) {
            case 404 -> reply(404, "NOT_FOUND", "Resource not found.");
            case 405 -> reply(405, "METHOD_NOT_ALLOWED", "Method not allowed.");
            case 406 -> reply(406, "NOT_ACCEPTABLE", "Requested format is not supported.");
            case 415 -> reply(415, "UNSUPPORTED_MEDIA_TYPE", "Unsupported content type.");
            default -> {
                if (status >= 400 && status < 500) yield reply(status, "INVALID_REQUEST", "The request is invalid.");
                LoggerFactory.getLogger("commerce.events").error("request.unexpected_failure");
                yield reply(500, "INTERNAL_ERROR", "The request could not be completed.");
            }
        };
    }

    private static ResponseEntity<Body> reply(int status, String code, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON)
                .body(new Body(code, message));
    }
}

@RestController
class ServletErrors implements ErrorController {
    @RequestMapping("/error")
    ResponseEntity<ApiErrors.Body> error(HttpServletRequest request) {
        Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        return ApiErrors.standard(status instanceof Integer s ? s : 404);
    }
}
