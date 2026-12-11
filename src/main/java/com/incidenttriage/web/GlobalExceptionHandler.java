package com.incidenttriage.web;

import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.incidenttriage.llm.LlmUnavailableException;
import com.incidenttriage.service.IncidentAlreadyResolvedException;
import com.incidenttriage.importer.InvalidImportFileException;
import com.incidenttriage.service.IncidentNotFoundException;
import com.incidenttriage.service.InvalidRunbookException;
import com.incidenttriage.service.LlmOutputException;
import com.incidenttriage.service.TriageRunNotFoundException;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every exception into the same {@link ApiError} JSON.
 * <p>
 * It extends Spring's {@code ResponseEntityExceptionHandler}, which already maps ~20 framework exceptions
 * (bad JSON, 405, 415, unknown path, missing request part, upload too large...) to the right status.
 * We only override how the body is written, plus add our own domain exceptions.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // ---- our domain exceptions ----

    @ExceptionHandler(IncidentNotFoundException.class)
    ResponseEntity<ApiError> notFound(IncidentNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), null);
    }

    @ExceptionHandler(TriageRunNotFoundException.class)
    ResponseEntity<ApiError> noTriageRun(TriageRunNotFoundException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), null);
    }

    @ExceptionHandler(IncidentAlreadyResolvedException.class)
    ResponseEntity<ApiError> alreadyResolved(IncidentAlreadyResolvedException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), null);
    }

    @ExceptionHandler(InvalidRunbookException.class)
    ResponseEntity<ApiError> invalidRunbook(InvalidRunbookException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), null);
    }

    @ExceptionHandler(InvalidImportFileException.class)
    ResponseEntity<ApiError> invalidImportFile(InvalidImportFileException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), null);
    }

    /** The model answered but never produced valid output: we are a gateway to a misbehaving upstream. */
    @ExceptionHandler(LlmOutputException.class)
    ResponseEntity<ApiError> badLlmOutput(LlmOutputException ex) {
        return build(HttpStatus.BAD_GATEWAY, ex.getMessage(), null);
    }

    @ExceptionHandler(LlmUnavailableException.class)
    ResponseEntity<ApiError> llmUnavailable(LlmUnavailableException ex) {
        log.warn("LLM unavailable: {}", ex.getMessage());
        return build(HttpStatus.SERVICE_UNAVAILABLE, "The language model is unavailable; try again shortly", null);
    }

    /** Last resort: log the details server-side, tell the client nothing about internals. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error", null);
    }

    // ---- framework exceptions: customise the ones where we can give a better message ----

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(fe -> fieldErrors.putIfAbsent(fe.getField(), fe.getDefaultMessage()));
        return respond(status, "Validation failed", fieldErrors);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (ex.getCause() instanceof InvalidFormatException ife && !ife.getPath().isEmpty()) {
            String field = ife.getPath().stream().map(ref -> ref.getFieldName() == null ? "[]" : ref.getFieldName())
                    .collect(Collectors.joining("."));
            String expected = ife.getTargetType().isEnum()
                    ? "must be one of " + Arrays.toString(ife.getTargetType().getEnumConstants())
                    : "has an invalid value";
            return respond(status, "Validation failed", Map.of(field, expected));
        }
        return respond(status, "Malformed JSON request body", null);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        Class<?> required = ex.getRequiredType();
        String expected = required == null ? "a different type"
                : required.isEnum() ? "one of " + Arrays.toString(required.getEnumConstants())
                : required.getSimpleName();
        return respond(status, "Invalid value for parameter '" + ex.getPropertyName() + "'; expected " + expected, null);
    }

    /** Every other framework exception passes through here, so they all share the same body shape. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        String message = ex instanceof org.springframework.web.ErrorResponse er && er.getBody().getDetail() != null
                ? er.getBody().getDetail()
                : HttpStatus.valueOf(status.value()).getReasonPhrase();
        return respond(status, message, null);
    }

    // ---- helpers ----

    private ResponseEntity<Object> respond(HttpStatusCode status, String message, Map<String, String> fieldErrors) {
        return ResponseEntity.status(status).body(apiError(status, message, fieldErrors));
    }

    private ResponseEntity<ApiError> build(HttpStatus status, String message, Map<String, String> fieldErrors) {
        return ResponseEntity.status(status).body(apiError(status, message, fieldErrors));
    }

    static ApiError apiError(HttpStatusCode status, String message, Map<String, String> fieldErrors) {
        return new ApiError(Instant.now(), status.value(), HttpStatus.valueOf(status.value()).getReasonPhrase(),
                message, MDC.get(RequestIdFilter.MDC_KEY), fieldErrors);
    }
}
