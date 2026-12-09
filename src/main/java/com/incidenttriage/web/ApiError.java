package com.incidenttriage.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;

/**
 * The one JSON shape every error in this API uses.
 *
 * @param requestId  value of the X-Request-Id header, so a reported error can be found in the logs
 * @param fieldErrors per-field validation messages, present only for 400s about the request body
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(Instant timestamp, int status, String error, String message,
                       String requestId, Map<String, String> fieldErrors) {
}
