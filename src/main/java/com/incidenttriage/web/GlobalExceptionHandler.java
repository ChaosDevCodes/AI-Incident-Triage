package com.incidenttriage.web;

import com.incidenttriage.llm.LlmUnavailableException;
import com.incidenttriage.service.IncidentAlreadyResolvedException;
import com.incidenttriage.service.IncidentNotFoundException;
import com.incidenttriage.service.InvalidRunbookException;
import com.incidenttriage.service.LlmOutputException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Translates exceptions into consistent JSON errors. Extended in phase (f). */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(IncidentNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(IncidentNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), null);
    }

    @ExceptionHandler(IncidentAlreadyResolvedException.class)
    ResponseEntity<ErrorResponse> alreadyResolved(IncidentAlreadyResolvedException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), null);
    }

    /** The model answered but never produced valid output: we are a gateway to a misbehaving upstream. */
    @ExceptionHandler(LlmOutputException.class)
    ResponseEntity<ErrorResponse> badLlmOutput(LlmOutputException ex) {
        return build(HttpStatus.BAD_GATEWAY, ex.getMessage(), null);
    }

    @ExceptionHandler(LlmUnavailableException.class)
    ResponseEntity<ErrorResponse> llmUnavailable(LlmUnavailableException ex) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, "The language model is unavailable; try again shortly", null);
    }

    @ExceptionHandler(InvalidRunbookException.class)
    ResponseEntity<ErrorResponse> invalidRunbook(InvalidRunbookException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorResponse> invalid(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(fe -> fieldErrors.putIfAbsent(fe.getField(), fe.getDefaultMessage()));
        return build(HttpStatus.BAD_REQUEST, "Validation failed", fieldErrors);
    }

    private ResponseEntity<ErrorResponse> build(HttpStatus status, String message, Map<String, String> fieldErrors) {
        return ResponseEntity.status(status).body(new ErrorResponse(
                Instant.now(), status.value(), status.getReasonPhrase(), message, fieldErrors));
    }
}
