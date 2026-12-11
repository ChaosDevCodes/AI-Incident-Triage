package com.incidenttriage.webhook;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Slack slash command endpoint: {@code POST /api/webhooks/slack}, verified with the app's signing secret. */
@RestController
@RequestMapping("/api/webhooks")
public class SlackController {

    private final SlackCommandService commands;
    private final WebhookProperties properties;

    public SlackController(SlackCommandService commands, WebhookProperties properties) {
        this.commands = commands;
        this.properties = properties;
    }

    @PostMapping(value = "/slack", consumes = "application/x-www-form-urlencoded")
    public Map<String, Object> slack(@RequestHeader(value = "X-Slack-Request-Timestamp", required = false) String timestamp,
                                     @RequestHeader(value = "X-Slack-Signature", required = false) String signature,
                                     @RequestBody String rawBody) {
        String secret = properties.slackSigningSecret();
        if (secret.isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Slack is disabled: set triage.webhooks.slack-signing-secret");
        }
        if (!new SlackSignatureVerifier(secret).verify(timestamp, signature, rawBody, Instant.now())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Slack signature");
        }
        Map<String, String> form = parse(rawBody);
        return commands.accept(form.get("text"), form.get("response_url"));
    }

    static Map<String, String> parse(String body) {
        Map<String, String> form = new HashMap<>();
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                form.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
        }
        return form;
    }
}
