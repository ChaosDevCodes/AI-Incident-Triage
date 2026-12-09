package com.incidenttriage.service;

import com.incidenttriage.domain.IncidentLimits;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.importer.ImportRecord;
import com.incidenttriage.importer.IncidentFileParser;
import com.incidenttriage.llm.LlmUnavailableException;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.vector.DocType;
import com.incidenttriage.vector.VectorIndex;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Imports real incidents from a CSV or JSON file. Every row goes through the same normalize/embed/index path as an
 * incident submitted by hand, so imported history is immediately searchable and usable by triage.
 * <p>
 * Design rules: a bad row never blocks good rows (it is reported with its row number); re-importing the same file
 * does not duplicate anything; a dry run validates without writing; and nothing is written if the embedding model is
 * down, because a pile of unsearchable incidents is not what anyone wants.
 */
@Service
public class IncidentImportService {

    private static final Logger log = LoggerFactory.getLogger(IncidentImportService.class);

    /** Enough to see the pattern in a bad file without producing a huge response. */
    static final int MAX_REPORTED_ERRORS = 100;

    private final IncidentFileParser parser;
    private final IncidentService incidentService;
    private final IncidentRepository repository;
    private final VectorIndex vectorIndex;

    public IncidentImportService(IncidentFileParser parser, IncidentService incidentService,
                                 IncidentRepository repository, VectorIndex vectorIndex) {
        this.parser = parser;
        this.incidentService = incidentService;
        this.repository = repository;
        this.vectorIndex = vectorIndex;
    }

    /**
     * Not transactional on purpose: each row is its own unit of work and embedding is slow, so one failing row must
     * not roll back (or hold a connection for) the rows around it.
     */
    public ImportResult importFile(String filename, byte[] content, boolean dryRun) {
        long started = System.nanoTime();
        List<ImportRecord> records = parser.parse(filename, content); // a bad file fails here, before anything else
        if (!dryRun) {
            requireEmbeddingBackend();
        }

        int imported = 0;
        int resolved = 0;
        int duplicates = 0;
        int skipped = 0;
        int notIndexed = 0;
        List<ImportResult.RowError> errors = new ArrayList<>();
        Set<String> seenInFile = new HashSet<>();

        for (ImportRecord record : records) {
            List<String> problems = record.parseError() != null ? List.of(record.parseError()) : validate(record);
            if (!problems.isEmpty()) {
                skipped++;
                addError(errors, record.row(), String.join("; ", problems));
                continue;
            }
            if (!seenInFile.add(identity(record)) || alreadyStored(record)) {
                duplicates++;
                continue;
            }
            boolean hasResolution = record.rootCause() != null;
            if (dryRun) {
                imported++;
                if (hasResolution) resolved++;
                continue;
            }
            boolean saved = false;
            try {
                StoredIncident stored = incidentService.store(new SubmitIncidentCommand(record.service(),
                        record.severity() == null ? null : Severity.valueOf(record.severity().toUpperCase(Locale.ROOT)),
                        record.title(),
                        record.logText(), record.stackTrace()));
                saved = true;
                imported++;
                if (!stored.indexed()) notIndexed++;
                if (hasResolution) {
                    incidentService.resolve(stored.incident().getId(), record.rootCause(), record.fix());
                    resolved++;
                }
            } catch (RuntimeException e) {
                // Log the class only: the message may contain row content, and the client must learn nothing internal.
                log.atWarn().setMessage("import row failed").addKeyValue("row", record.row())
                        .addKeyValue("error", e.getClass().getSimpleName()).log();
                if (saved) {
                    addError(errors, record.row(), "Saved, but its resolution could not be recorded; see the server log");
                } else {
                    skipped++;
                    addError(errors, record.row(), "Row could not be saved (unexpected error); see the server log");
                }
            }
        }

        ImportResult result = new ImportResult(dryRun, records.size(), imported, resolved, duplicates, skipped,
                notIndexed, List.copyOf(errors));
        log.atInfo().setMessage("import completed").addKeyValue("dryRun", dryRun).addKeyValue("rows", records.size())
                .addKeyValue("imported", imported).addKeyValue("resolved", resolved)
                .addKeyValue("duplicates", duplicates).addKeyValue("skipped", skipped)
                .addKeyValue("notIndexed", notIndexed)
                .addKeyValue("latencyMs", (System.nanoTime() - started) / 1_000_000).log();
        return result;
    }

    /** Collects ALL problems of a row, so the user can fix a row in one go instead of one error at a time. */
    private List<String> validate(ImportRecord r) {
        List<String> problems = new ArrayList<>();
        optionalText(problems, "service", r.service(), IncidentLimits.SERVICE_MAX);
        requireText(problems, "title", r.title(), IncidentLimits.TITLE_MAX);
        optionalText(problems, "logText", r.logText(), IncidentLimits.LOG_TEXT_MAX);
        optionalText(problems, "stackTrace", r.stackTrace(), IncidentLimits.STACK_TRACE_MAX);

        // Service and severity may be left out (set after the import), but a severity that IS given must be valid.
        if (r.severity() != null && !isSeverity(r.severity())) {
            String shown = r.severity().length() > 30 ? r.severity().substring(0, 30) + "..." : r.severity();
            problems.add("severity '" + shown + "' is not valid; use one of "
                    + Arrays.stream(Severity.values()).map(Enum::name).collect(Collectors.joining(", ")));
        }

        if ((r.rootCause() == null) != (r.fix() == null)) {
            problems.add("rootCause and fix must be given together");
        }
        optionalText(problems, "rootCause", r.rootCause(), IncidentLimits.ROOT_CAUSE_MAX);
        optionalText(problems, "fix", r.fix(), IncidentLimits.FIX_MAX);
        return problems;
    }

    private static void requireText(List<String> problems, String field, String value, int max) {
        if (value == null) {
            problems.add(field + " is required");
        } else {
            optionalText(problems, field, value, max);
        }
    }

    /** Reports the length only, never the content: logs can hold secrets and error responses get copied around. */
    private static void optionalText(List<String> problems, String field, String value, int max) {
        if (value != null && value.length() > max) {
            problems.add(field + " is too long (" + value.length() + " characters, maximum " + max + ")");
        }
    }

    private static boolean isSeverity(String value) {
        try {
            Severity.valueOf(value.toUpperCase(Locale.ROOT));
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private boolean alreadyStored(ImportRecord r) {
        return repository.existsByServiceAndTitleAndLogTextAndStackTrace(r.service(), r.title(), r.logText(), r.stackTrace());
    }

    /** Two rows are the same incident when service, title, log and stack trace match. Severity may differ. */
    private static String identity(ImportRecord r) {
        return Arrays.asList(r.service(), r.title(), r.logText(), r.stackTrace()).stream()
                .map(v -> v == null ? "\u0000null" : v)
                .collect(Collectors.joining("\u0001"));
    }

    private static void addError(List<ImportResult.RowError> errors, int row, String message) {
        if (errors.size() < MAX_REPORTED_ERRORS) {
            errors.add(new ImportResult.RowError(row, message));
        }
    }

    /** Pre-flight: one tiny embedding call, so we fail before writing anything if Ollama is not reachable. */
    private void requireEmbeddingBackend() {
        try {
            vectorIndex.search("import preflight check", DocType.INCIDENT, 1, 0.99);
        } catch (RuntimeException e) {
            throw new LlmUnavailableException("The embedding model is unavailable; start Ollama before importing, "
                    + "or add dryRun=true to only validate the file", e);
        }
    }
}
