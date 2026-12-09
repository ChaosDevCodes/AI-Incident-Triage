package com.incidenttriage.normalize;

import org.springframework.stereotype.Component;

@Component
public class LogNormalizer {

    public String normalize(String text) {
        return text.replaceAll(
                "\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}([.,]\\d+)?(Z|[+-]\\d{2}:?\\d{2})?", "<TS>");
    }
}
