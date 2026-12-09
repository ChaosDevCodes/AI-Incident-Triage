package com.incidenttriage.llm;

import java.util.List;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

/** {@link LlmClient} backed by whatever Spring AI {@link ChatModel} is configured (Ollama by default). */
@Component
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
}
