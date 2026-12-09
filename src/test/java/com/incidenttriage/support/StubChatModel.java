package com.incidenttriage.support;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * Deterministic stand-in for the LLM in integration tests. It "reasons" by reading the ids out of the
 * prompt it receives and citing the first one, so the tests also prove the retrieved context reached the prompt.
 * Modes let tests simulate a well-behaved model, garbage output, a flaky model and a dead model.
 */
public class StubChatModel implements ChatModel {

    public enum Mode { CITE_CONTEXT, GARBAGE, GARBAGE_THEN_CITE_CONTEXT, DOWN }

    private static final Pattern INCIDENT = Pattern.compile("\\[INCIDENT ([0-9a-f-]{36})]");
    private static final Pattern RUNBOOK = Pattern.compile("\\[RUNBOOK ([0-9a-f-]{36})]");

    private volatile Mode mode = Mode.CITE_CONTEXT;
    private final AtomicInteger calls = new AtomicInteger();
    private volatile String lastUserPrompt;

    public void reset(Mode newMode) {
        mode = newMode;
        calls.set(0);
        lastUserPrompt = null;
    }

    public int calls() {
        return calls.get();
    }

    public String lastUserPrompt() {
        return lastUserPrompt;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        int callNumber = calls.incrementAndGet();
        lastUserPrompt = prompt.getUserMessage().getText();
        String text = switch (mode) {
            case DOWN -> throw new IllegalStateException("stub: connection refused");
            case GARBAGE -> "I think the database is slow, you should restart it.";
            case GARBAGE_THEN_CITE_CONTEXT -> callNumber == 1 ? "```not json```" : citeContext(lastUserPrompt);
            case CITE_CONTEXT -> citeContext(lastUserPrompt);
        };
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private static String citeContext(String userPrompt) {
        Matcher incident = INCIDENT.matcher(userPrompt);
        Matcher runbook = RUNBOOK.matcher(userPrompt);
        String reference = incident.find()
                ? "{\"incidentId\": \"" + incident.group(1) + "\", \"snippet\": \"same symptoms as a past incident\"}"
                : runbook.find()
                ? "{\"runbookId\": \"" + runbook.group(1) + "\", \"snippet\": \"runbook mitigation\"}"
                : "{\"incidentId\": \"00000000-0000-0000-0000-000000000000\", \"snippet\": \"none\"}";
        return """
                {"likelyRootCause": "Stubbed analysis based on the retrieved context",
                 "suggestedFixes": ["Apply the documented fix"],
                 "confidence": "MEDIUM",
                 "references": [%s]}""".formatted(reference);
    }
}
