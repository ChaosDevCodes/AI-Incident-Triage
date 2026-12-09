package com.incidenttriage.support;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.LoggerFactory;

/** Captures log events of one logger (or the root logger) so tests can assert on what was logged. */
public final class LogCapture implements AutoCloseable {

    private final Logger logger;
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    private LogCapture(Logger logger) {
        this.logger = logger;
        appender.start();
        logger.addAppender(appender);
    }

    public static LogCapture of(Class<?> type) {
        return new LogCapture((Logger) LoggerFactory.getLogger(type));
    }

    public static LogCapture root() {
        return new LogCapture((Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME));
    }

    public List<ILoggingEvent> events() {
        return List.copyOf(appender.list);
    }

    /** The first event whose message equals {@code message}. */
    public ILoggingEvent event(String message) {
        return appender.list.stream().filter(e -> e.getFormattedMessage().equals(message)).findFirst()
                .orElseThrow(() -> new AssertionError("No log event with message '" + message + "'. Got: "
                        + appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList()));
    }

    public static Map<String, Object> fields(ILoggingEvent event) {
        Map<String, Object> fields = new LinkedHashMap<>();
        if (event.getKeyValuePairs() != null) {
            event.getKeyValuePairs().forEach(kv -> fields.put(kv.key, kv.value));
        }
        return fields;
    }

    /** Everything an event could contain, flattened to one string: message, key-values and exception. */
    public static String everything(ILoggingEvent event) {
        StringBuilder sb = new StringBuilder(event.getFormattedMessage());
        fields(event).forEach((k, v) -> sb.append(' ').append(k).append('=').append(v));
        if (event.getThrowableProxy() != null) {
            sb.append(' ').append(event.getThrowableProxy().getMessage());
        }
        return sb.toString();
    }

    @Override
    public void close() {
        logger.detachAppender(appender);
        appender.stop();
    }
}
