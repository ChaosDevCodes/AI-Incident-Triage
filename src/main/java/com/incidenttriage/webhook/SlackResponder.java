package com.incidenttriage.webhook;

import java.util.Map;

/** Delivers a delayed answer to a Slack slash command through its {@code response_url}. */
public interface SlackResponder {

    void respond(String responseUrl, Map<String, Object> message);
}
