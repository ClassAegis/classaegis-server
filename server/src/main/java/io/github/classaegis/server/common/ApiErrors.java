package io.github.classaegis.server.common;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.http.converter.HttpMessageNotReadableException;
import java.util.Map;
import java.util.UUID;

@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<?> api(ApiException e, HttpServletRequest request) {
        return ResponseEntity.status(e.status).body(Map.of("code", e.code, "message", e.getMessage(), "requestId", requestId(request)));
    }
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class, IllegalArgumentException.class})
    public ResponseEntity<?> invalid(Exception e, HttpServletRequest r) { return api(ApiException.invalid("invalid request"), r); }
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<?> duplicate(Exception e, HttpServletRequest r) { return api(new ApiException(409, "E_DUPLICATE", "conflicting resource"), r); }
    @ExceptionHandler({org.springframework.web.bind.MissingServletRequestParameterException.class,org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    public ResponseEntity<?> arguments(Exception e,HttpServletRequest r) { return api(ApiException.invalid("invalid request parameters"),r); }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> unavailable(Exception e,HttpServletRequest r) {
        org.slf4j.LoggerFactory.getLogger(ApiErrors.class).error("Request failed ({})",e.getClass().getSimpleName());
        return api(new ApiException(500,"E_SERVER_UNAVAILABLE","service temporarily unavailable"),r);
    }
    private String requestId(HttpServletRequest r) {
        String value = r.getHeader("X-Ocm-Request-Id");
        return value != null && value.matches("[a-zA-Z0-9-]{1,64}") ? value : UUID.randomUUID().toString();
    }
}
