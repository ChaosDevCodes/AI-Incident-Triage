package com.incidenttriage.web;

import com.incidenttriage.llm.TriageResult;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.TriageListener;
import com.incidenttriage.service.TriageService;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Live triage over Server-Sent Events. Events: {@code status} (retrieving, generating, retrying), {@code token}
 * (a piece of the model's raw reply), then exactly one of {@code result} (the validated {@link TriageResult}) or
 * {@code error}. It is a POST, so browsers use fetch streaming rather than EventSource.
 */
@RestController
@RequestMapping("/api/incidents")
public class TriageStreamController {

    private static final Logger log = LoggerFactory.getLogger(TriageStreamController.class);
    private static final long TIMEOUT_MS = 5 * 60_000L;

    private final IncidentService incidentService;
    private final TriageService triageService;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public TriageStreamController(IncidentService incidentService, TriageService triageService) {
        this.incidentService = incidentService;
        this.triageService = triageService;
    }

    @PostMapping(value = "/{id}/triage/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable UUID id) {
        incidentService.get(id); // an unknown id is a normal 404 JSON error, not a broken stream
        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
        executor.execute(() -> run(id, emitter));
        return emitter;
    }

    private void run(UUID id, SseEmitter emitter) {
        try {
            TriageResult result = triageService.triage(id, new TriageListener() {
                @Override
                public void status(String step) {
                    send(emitter, "status", Map.of("step", step));
                }

                @Override
                public void token(String text) {
                    send(emitter, "token", Map.of("text", text));
                }
            });
            send(emitter, "result", result);
            emitter.complete();
        } catch (ClientGone gone) {
            emitter.complete();
        } catch (RuntimeException e) {
            log.warn("Streaming triage failed for incident {}: {}", id, e.toString());
            try {
                send(emitter, "error", Map.of("message", e.getMessage() == null ? "Triage failed" : e.getMessage()));
            } catch (ClientGone ignored) {
                // nobody is listening any more
            }
            emitter.complete();
        }
    }

    private static final class ClientGone extends RuntimeException {
        ClientGone(Throwable cause) {
            super(cause);
        }
    }

    private static void send(SseEmitter emitter, String name, Object data) {
        try {
            emitter.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            throw new ClientGone(e);
        }
    }
}
