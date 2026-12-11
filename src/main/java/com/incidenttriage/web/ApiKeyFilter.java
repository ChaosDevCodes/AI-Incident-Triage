package com.incidenttriage.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Shared-secret protection for the API. Rules, in order:
 * <ol>
 *   <li>Nothing is checked unless a key is configured (open demo by default).</li>
 *   <li>Only {@code /api/**} is protected; health, metrics, docs and CORS preflight stay open.</li>
 *   <li>{@code /api/webhooks/**} has its own token, checked by the webhook controller.</li>
 *   <li>{@code /api/admin/**} needs the admin key if one is set, otherwise the api key.</li>
 *   <li>Everything else needs the api key (the admin key is accepted too); with no api key it is open.</li>
 * </ol>
 * Keys are compared in constant time and never logged.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class ApiKeyFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-API-Key";

    private final SecurityProperties properties;
    private final ObjectMapper objectMapper;

    public ApiKeyFilter(SecurityProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !properties.enabled()
                || !path.startsWith("/api/")
                || path.startsWith("/api/webhooks/")
                || HttpMethod.OPTIONS.matches(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String supplied = request.getHeader(HEADER);
        boolean admin = request.getRequestURI().startsWith("/api/admin/");
        if (allowed(supplied, admin)) {
            chain.doFilter(request, response);
            return;
        }
        HttpStatus status = supplied == null || supplied.isBlank() ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN;
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), GlobalExceptionHandler.apiError(status,
                status == HttpStatus.UNAUTHORIZED ? "Missing " + HEADER + " header" : "Invalid API key", null));
    }

    private boolean allowed(String supplied, boolean adminPath) {
        String api = properties.apiKey();
        String adminKey = properties.adminKey();
        if (!adminPath && api.isBlank()) {
            return true; // only the admin endpoints are protected
        }
        if (supplied == null) {
            return false;
        }
        if (adminPath) {
            String required = adminKey.isBlank() ? api : adminKey;
            return !required.isBlank() && matches(supplied, required);
        }
        return (!api.isBlank() && matches(supplied, api)) || (!adminKey.isBlank() && matches(supplied, adminKey));
    }

    private static boolean matches(String supplied, String expected) {
        return MessageDigest.isEqual(supplied.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
    }
}
