package com.incidenttriage.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ApiKeyFilterTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private int call(SecurityProperties props, String method, String path, String key) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        if (key != null) {
            request.addHeader(ApiKeyFilter.HEADER, key);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        new ApiKeyFilter(props, mapper).doFilter(request, response, chain);
        return chain.getRequest() != null && response.getStatus() == 200 ? 200 : response.getStatus();
    }

    @Test
    void everythingIsOpenWhenNoKeyIsConfigured() throws Exception {
        assertThat(call(new SecurityProperties("", ""), "GET", "/api/incidents", null)).isEqualTo(200);
        assertThat(call(new SecurityProperties("", ""), "POST", "/api/admin/seed", null)).isEqualTo(200);
    }

    @Test
    void apiKeyIsRequiredAndCheckedOnApiPaths() throws Exception {
        SecurityProperties props = new SecurityProperties("secret", "");

        assertThat(call(props, "GET", "/api/incidents", null)).isEqualTo(401);
        assertThat(call(props, "GET", "/api/incidents", "wrong")).isEqualTo(403);
        assertThat(call(props, "GET", "/api/incidents", "secret")).isEqualTo(200);
    }

    @Test
    void healthMetricsPreflightAndWebhooksStayOpen() throws Exception {
        SecurityProperties props = new SecurityProperties("secret", "");

        assertThat(call(props, "GET", "/actuator/health", null)).isEqualTo(200);
        assertThat(call(props, "GET", "/actuator/prometheus", null)).isEqualTo(200);
        assertThat(call(props, "OPTIONS", "/api/incidents", null)).isEqualTo(200);
        assertThat(call(props, "POST", "/api/webhooks/alertmanager", null)).isEqualTo(200);
    }

    @Test
    void adminEndpointsNeedTheAdminKeyWhenOneIsSet() throws Exception {
        SecurityProperties props = new SecurityProperties("user-key", "admin-key");

        assertThat(call(props, "POST", "/api/admin/seed", "user-key")).isEqualTo(403);
        assertThat(call(props, "POST", "/api/admin/seed", "admin-key")).isEqualTo(200);
        assertThat(call(props, "GET", "/api/incidents", "admin-key")).isEqualTo(200);
    }

    @Test
    void anAdminKeyAloneLeavesTheRestOfTheApiOpen() throws Exception {
        SecurityProperties props = new SecurityProperties("", "admin-key");

        assertThat(call(props, "GET", "/api/incidents", null)).isEqualTo(200);
        assertThat(call(props, "POST", "/api/admin/reindex", null)).isEqualTo(401);
        assertThat(call(props, "POST", "/api/admin/reindex", "admin-key")).isEqualTo(200);
    }

    @Test
    void withOnlyAnApiKeyAdminEndpointsUseItToo() throws Exception {
        SecurityProperties props = new SecurityProperties("secret", "");

        assertThat(call(props, "POST", "/api/admin/seed", "secret")).isEqualTo(200);
        assertThat(call(props, "POST", "/api/admin/seed", null)).isEqualTo(401);
    }
}
