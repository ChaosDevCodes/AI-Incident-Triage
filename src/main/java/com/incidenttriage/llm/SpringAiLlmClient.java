package com.incidenttriage.llm;

import java.util.List;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** {@link LlmClient} backed by whatever Spring AI {@link ChatModel} is configured (Ollama by default). */
@Component
@ConditionalOnProperty(name = "triage.llm.provider", havingValue = "ollama", matchIfMissing = true)
public class SpringAiLlmClient implements LlmClient {

    private final ChatModel chatModel;

    public SpringAiLlmClient(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        try {
            ChatResponse response = chatModel.call(
                    new Prompt(List.of(new SystemMessage(systemPrompt), new UserMessage(userPrompt))));
            return response.getResult().getOutput().getText();
        } catch (RuntimeException e) {
            // Spring AI has already retried transient failures (see spring.ai.retry.* in application.yml).
            throw new LlmUnavailableException("The language model call failed: " + e.getMessage(), e);
        }
    }

    @Override
    public String stream(String systemPrompt, String userPrompt, java.util.function.Consumer<String> onToken) {
        StringBuilder whole = new StringBuilder();
        try {
            chatModel.stream(new Prompt(List.of(new SystemMessage(systemPrompt), new UserMessage(userPrompt))))
                    .toIterable()
                    .forEach(chunk -> {
                        if (chunk.getResult() == null || chunk.getResult().getOutput() == null) {
                            return;
                        }
                        String piece = chunk.getResult().getOutput().getText();
                        if (piece != null && !piece.isEmpty()) {
                            whole.append(piece);
                            onToken.accept(piece);
                        }
                    });
        } catch (RuntimeException e) {
            throw new LlmUnavailableException("The language model call failed: " + e.getMessage(), e);
        }
        return whole.toString();
    }
}
