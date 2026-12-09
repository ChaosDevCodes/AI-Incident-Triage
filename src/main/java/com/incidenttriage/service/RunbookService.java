package com.incidenttriage.service;

import com.incidenttriage.chunk.MarkdownChunker;
import com.incidenttriage.chunk.RunbookChunk;
import com.incidenttriage.domain.Runbook;
import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.vector.DocType;
import com.incidenttriage.vector.VectorEntry;
import com.incidenttriage.vector.VectorIndex;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RunbookService {

    private static final int MAX_FILENAME = 255; // runbooks.filename column
    private static final int MAX_TITLE = 300;    // runbooks.title column
    private static final Pattern H1 = Pattern.compile("^#\\s+(\\S.*)$");

    private final RunbookRepository repository;
    private final VectorIndex vectorIndex;
    private final MarkdownChunker chunker;

    public RunbookService(RunbookRepository repository, VectorIndex vectorIndex, MarkdownChunker chunker) {
        this.repository = repository;
        this.vectorIndex = vectorIndex;
        this.chunker = chunker;
    }

    /**
     * Transactional on purpose: the vector rows are written through the same DataSource, so if embedding fails
     * halfway, the runbook row and any chunks already written roll back together. An upload is all-or-nothing,
     * unlike incident submit where the incident must be recorded even if the AI side is down.
     */
    @Transactional
    public RunbookUploadResult upload(String originalFilename, String content) {
        String filename = cleanFilename(originalFilename);
        if (content == null || content.isBlank()) {
            throw new InvalidRunbookException("Runbook is empty");
        }

        Runbook runbook = repository.save(new Runbook(titleOf(content, filename), filename));
        List<RunbookChunk> chunks = chunker.chunk(content);
        for (RunbookChunk chunk : chunks) {
            vectorIndex.upsert(new VectorEntry(UUID.randomUUID(), DocType.RUNBOOK_CHUNK, runbook.getId(), chunk.text()));
        }
        return new RunbookUploadResult(runbook, chunks.size());
    }

    private static String cleanFilename(String original) {
        if (original == null || original.isBlank()) {
            throw new InvalidRunbookException("Runbook filename is required (.md or .txt)");
        }
        // Browsers/clients may send a path; keep only the last segment so '../../x' cannot leak into our data.
        String name = original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1);
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".md") && !lower.endsWith(".txt")) {
            throw new InvalidRunbookException("Only .md or .txt runbooks are supported");
        }
        if (name.length() > MAX_FILENAME) {
            throw new InvalidRunbookException("Filename is longer than " + MAX_FILENAME + " characters");
        }
        return name;
    }

    /** Title = the first line if it is a '# Heading', otherwise the filename without its extension. */
    private static String titleOf(String content, String filename) {
        String firstLine = content.strip().lines().findFirst().orElse("");
        Matcher m = H1.matcher(firstLine);
        String title = m.matches() ? m.group(1).trim() : filename.substring(0, filename.lastIndexOf('.'));
        return title.length() > MAX_TITLE ? title.substring(0, MAX_TITLE) : title;
    }
}
