package com.incidenttriage.importer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

/**
 * Turns an uploaded .csv or .json file into raw rows. Field names are matched leniently ("log_text", "Log Text" and
 * "logText" are the same field) because real exports never agree on naming. Unknown columns are ignored.
 */
@Component
public class IncidentFileParser {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> REQUIRED = List.of("service", "severity", "title");
    private static final List<String> FIELDS =
            List.of("service", "severity", "title", "logtext", "stacktrace", "rootcause", "fix");

    private final ImportProperties properties;

    public IncidentFileParser(ImportProperties properties) {
        this.properties = properties;
    }

    public List<ImportRecord> parse(String filename, byte[] content) {
        String name = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        boolean csv = name.endsWith(".csv");
        if (!csv && !name.endsWith(".json")) {
            throw new InvalidImportFileException("Unsupported file type: upload a .json or .csv file");
        }
        String text = new String(content, StandardCharsets.UTF_8);
        if (text.startsWith("﻿")) {
            text = text.substring(1); // Excel writes a byte-order mark at the start of UTF-8 CSV files
        }
        if (text.isBlank()) {
            throw new InvalidImportFileException("The file is empty");
        }
        List<ImportRecord> rows = csv ? parseCsv(text) : parseJson(text);
        if (rows.isEmpty()) {
            throw new InvalidImportFileException("The file contains no incident rows");
        }
        return rows;
    }

    // ------------------------------------------------------------------ CSV

    private List<ImportRecord> parseCsv(String text) {
        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setHeader()                 // read the column names from the first line
                .setSkipHeaderRecord(true)
                .setIgnoreEmptyLines(true)
                .get();
        try (CSVParser parser = CSVParser.parse(text, format)) {
            Map<String, Integer> columns = columnIndexes(parser.getHeaderNames());
            List<ImportRecord> rows = new ArrayList<>();
            int row = 0;
            for (CSVRecord record : parser) {
                row++;
                requireWithinLimit(row);
                rows.add(new ImportRecord(row, cell(record, columns, "service"), cell(record, columns, "severity"),
                        cell(record, columns, "title"), cell(record, columns, "logtext"),
                        cell(record, columns, "stacktrace"), cell(record, columns, "rootcause"),
                        cell(record, columns, "fix"), null));
            }
            return rows;
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            throw new InvalidImportFileException("The file is not valid CSV: " + e.getMessage());
        }
    }

    /** Maps each recognised normalised column name to its position; rejects missing required and repeated columns. */
    private Map<String, Integer> columnIndexes(List<String> headers) {
        Map<String, Integer> columns = new HashMap<>();
        for (int i = 0; i < headers.size(); i++) {
            String key = normalize(headers.get(i));
            if (!FIELDS.contains(key)) {
                continue; // unknown column: ignored
            }
            if (columns.put(key, i) != null) {
                throw new InvalidImportFileException("Column '" + key + "' appears more than once");
            }
        }
        for (String required : REQUIRED) {
            if (!columns.containsKey(required)) {
                throw new InvalidImportFileException("Missing required column: " + required);
            }
        }
        return columns;
    }

    private static String cell(CSVRecord record, Map<String, Integer> columns, String field) {
        Integer index = columns.get(field);
        // A short row (fewer cells than the header) simply has no value for the trailing columns.
        return index == null || index >= record.size() ? null : clean(record.get(index));
    }

    // ------------------------------------------------------------------ JSON

    private List<ImportRecord> parseJson(String text) {
        JsonNode root;
        try {
            root = JSON.readTree(text);
        } catch (JsonProcessingException e) {
            // e.getMessage() can echo part of the file, so only report where the problem is.
            throw new InvalidImportFileException("The file is not valid JSON (near line " + e.getLocation().getLineNr() + ")");
        }
        if (root == null || !root.isArray()) {
            throw new InvalidImportFileException("The JSON must be an array of incident objects: [ {...}, {...} ]");
        }
        List<ImportRecord> rows = new ArrayList<>();
        int row = 0;
        for (JsonNode element : root) {
            row++;
            requireWithinLimit(row);
            rows.add(element.isObject() ? jsonRecord(row, element)
                    : ImportRecord.unreadable(row, "Row " + row + " is not a JSON object"));
        }
        return rows;
    }

    private ImportRecord jsonRecord(int row, JsonNode object) {
        Map<String, String> values = new HashMap<>();
        for (Map.Entry<String, JsonNode> entry : object.properties()) {
            String key = normalize(entry.getKey());
            if (!FIELDS.contains(key)) {
                continue;
            }
            JsonNode value = entry.getValue();
            if (value.isContainerNode()) {
                return ImportRecord.unreadable(row, "Field '" + key + "' must be text, not an object or array");
            }
            if (values.containsKey(key)) {
                return ImportRecord.unreadable(row, "Field '" + key + "' appears more than once");
            }
            values.put(key, value.isNull() ? null : clean(value.asText()));
        }
        return new ImportRecord(row, values.get("service"), values.get("severity"), values.get("title"),
                values.get("logtext"), values.get("stacktrace"), values.get("rootcause"), values.get("fix"), null);
    }

    // ------------------------------------------------------------------ shared

    private void requireWithinLimit(int row) {
        if (row > properties.maxRows()) {
            throw new InvalidImportFileException(
                    "The file has more than " + properties.maxRows() + " rows; split it into smaller files");
        }
    }

    /** "Log Text", "log_text" and "logText" all become "logtext". */
    private static String normalize(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** Surrounding whitespace is removed and an empty value counts as missing. */
    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }
}
