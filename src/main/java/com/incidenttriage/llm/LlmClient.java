package com.incidenttriage.llm;

/**
 * The only thing the triage logic needs from a language model: text in, text out.
 * Keeping it this small lets unit tests replace the model with a mock and lets us swap providers freely.
 */
public interface LlmClient {

    /**
     * @param systemPrompt instructions and rules for the model
     * @param userPrompt   the task and its data
     * @return the model's raw text reply (may be null or malformed; callers must validate it)
     * @throws LlmUnavailableException if the model could not be reached or failed
     */
    String complete(String systemPrompt, String userPrompt);

    /**
     * Like {@link #complete} but hands each piece of the reply to {@code onToken} as it is produced, and still
     * returns the whole reply. The default does not stream: it delivers the full reply as one piece.
     */
    default String stream(String systemPrompt, String userPrompt, java.util.function.Consumer<String> onToken) {
        String reply = complete(systemPrompt, userPrompt);
        if (reply != null) {
            onToken.accept(reply);
        }
        return reply;
    }
}
