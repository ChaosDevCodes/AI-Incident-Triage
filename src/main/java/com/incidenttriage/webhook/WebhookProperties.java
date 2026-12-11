package com.incidenttriage.webhook;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param token              shared secret for {@code /api/webhooks/alertmanager} and {@code /generic}, sent as
 *                           {@code X-Webhook-Token}. Empty (default) = those endpoints are disabled.
 * @param slackSigningSecret Slack app signing secret for {@code /api/webhooks/slack}. Empty = disabled.
 * @param publicUrl          base URL of the UI, used for links in Slack messages
 */
@ConfigurationProperties(prefix = "triage.webhooks")
public record WebhookProperties(@DefaultValue("") String token,
                                @DefaultValue("") String slackSigningSecret,
                                @DefaultValue("http://localhost:4200") String publicUrl) {
}
