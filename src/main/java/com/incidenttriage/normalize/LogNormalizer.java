package com.incidenttriage.normalize;

import org.springframework.stereotype.Component;

@Component
public class LogNormalizer {

    public String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text
                .replaceAll("\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}([.,]\\d+)?(Z|[+-]\\d{2}:?\\d{2})?", "<TS>")
                .replaceAll("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}", "<UUID>")
                .replaceAll("\\b\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?\\b", "<IP>")
                .replaceAll("\\b0x[0-9a-fA-F]+\\b", "<HEX>")
                .replaceAll("(?<![A-Za-z0-9])\\d+", "<NUM>")
                .replaceAll("\\s+", " ")
                .trim();
    }
}
