package com.incidenttriage.redact;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SensitiveDataRedactorTest {

    private final SensitiveDataRedactor redactor = new SensitiveDataRedactor(true);

    @Test
    void masksPasswordInConnectionUrlButKeepsHost() {
        assertThat(redactor.redact("jdbc fail postgres://app:hunter2@db.internal:5432/orders"))
                .isEqualTo("jdbc fail postgres://<CREDENTIALS>@db.internal:5432/orders");
    }

    @Test
    void masksKeyValueSecrets() {
        assertThat(redactor.redact("login failed password=hunter2 user=bob"))
                .isEqualTo("login failed password=<SECRET> user=bob");
        assertThat(redactor.redact("{\"api_key\": \"abc123XYZ\", \"retry\": 3}"))
                .isEqualTo("{\"api_key\": \"<SECRET>\", \"retry\": 3}");
    }

    @Test
    void masksBearerTokensAndJwts() {
        assertThat(redactor.redact("Authorization: Bearer abcdef1234567890")).isEqualTo("Authorization: Bearer <SECRET>");
        assertThat(redactor.redact("jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjMifQ.sig_nature rejected"))
                .isEqualTo("jwt <JWT> rejected");
    }

    @Test
    void masksCloudAndVcsKeys() {
        assertThat(redactor.redact("key AKIAIOSFODNN7EXAMPLE used")).isEqualTo("key <SECRET> used");
        assertThat(redactor.redact("ghp_abcdefghijklmnopqrstuvwxyz0123456789")).isEqualTo("<SECRET>");
    }

    @Test
    void masksEmailsAndCardNumbers() {
        assertThat(redactor.redact("user jane.doe@example.com card 4111 1111 1111 1111"))
                .isEqualTo("user <EMAIL> card <CARD>");
    }

    @Test
    void masksPrivateKeyBlocks() {
        assertThat(redactor.redact("x -----BEGIN RSA PRIVATE KEY-----\nMIIabc\n-----END RSA PRIVATE KEY----- y"))
                .isEqualTo("x <PRIVATE_KEY> y");
    }

    @Test
    void leavesOrdinaryErrorTextAlone() {
        String text = "HikariPool-1 - Connection is not available, request timed out after 30000ms at OrderService.java:142";
        assertThat(redactor.redact(text)).isEqualTo(text);
    }

    @Test
    void doesNothingWhenDisabledOrNull() {
        assertThat(new SensitiveDataRedactor(false).redact("password=x")).isEqualTo("password=x");
        assertThat(redactor.redact(null)).isNull();
    }
}
