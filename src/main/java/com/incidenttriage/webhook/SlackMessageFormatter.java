package com.incidenttriage.webhook;

import com.incidenttriage.llm.TriageResult;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Builds the Slack message (mrkdwn) for a triage answer. */
final class SlackMessageFormatter {

    private SlackMessageFormatter() {
    }

    static Map<String, Object> triage(TriageResult result, UUID incidentId, String publicUrl) {
        String link = publicUrl.replaceAll("/+$", "") + "/incidents/" + incidentId;
        StringBuilder text = new StringBuilder();
        if (TriageResult.INSUFFICIENT_DATA.equals(result.likelyRootCause())) {
            text.append("*Not enough data to suggest a cause.* Nothing relevant was found in past incidents or runbooks, ")
                    .append("so no guess was made.");
        } else {
            text.append("*Likely root cause* (confidence ").append(result.confidence()).append(")\n")
                    .append(escape(result.likelyRootCause()));
            if (!result.suggestedFixes().isEmpty()) {
                text.append("\n\n*Suggested fixes*");
                int n = 1;
                for (String fix : result.suggestedFixes()) {
                    text.append('\n').append(n++).append(". ").append(escape(fix));
                }
            }
            if (!result.references().isEmpty()) {
                text.append("\n\n_Based on ").append(result.references().size()).append(" source")
                        .append(result.references().size() == 1 ? "" : "s").append(" from past incidents and runbooks._");
            }
        }
        text.append("\n\n<").append(link).append("|Open the incident>");
        return message("in_channel", text.toString());
    }

    static Map<String, Object> message(String responseType, String text) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("response_type", responseType);
        body.put("text", text);
        return body;
    }

    /** Slack treats &, < and > as markup; model and log text must not be able to inject links or mentions. */
    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
