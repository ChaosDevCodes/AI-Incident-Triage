package com.incidenttriage.chunk;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Splits a runbook into chunks for embedding: first at markdown headings; small neighbouring sections are packed
 * together up to the size limit; sections that are too long are cut with a sliding window that overlaps and only
 * breaks at whitespace.
 */
@Component
public class MarkdownChunker {

    private static final String SEPARATOR = "\n\n";
    private static final Pattern HEADING = Pattern.compile("^#{1,6}\\s+(\\S.*)$");

    private record Section(String headingLine, String heading, String body) {
    }

    private final int maxChars;
    private final int overlapChars;

    public MarkdownChunker(ChunkingProperties properties) {
        this.maxChars = properties.maxChars();
        this.overlapChars = properties.overlapChars();
    }

    public List<RunbookChunk> chunk(String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        List<RunbookChunk> chunks = new ArrayList<>();
        StringBuilder packed = new StringBuilder();
        List<String> packedHeadings = new ArrayList<>();

        for (Section section : splitIntoSections(content)) {
            String body = section.body().trim();
            if (body.isEmpty()) {
                continue; // a heading with nothing under it carries no information
            }
            String prefix = section.headingLine() == null ? "" : section.headingLine() + "\n";
            String unit = prefix + body;

            if (unit.length() > maxChars) {
                // Too long for one chunk: emit what we have packed, then split this section on its own.
                flush(chunks, packed, packedHeadings);
                for (String piece : window(body)) {
                    chunks.add(new RunbookChunk(chunks.size(), section.heading(), prefix + piece));
                }
                continue;
            }
            // Pack small sections together (e.g. "Symptoms" + "Mitigation") so a retrieved chunk carries the fix too.
            if (!packed.isEmpty() && packed.length() + SEPARATOR.length() + unit.length() > maxChars) {
                flush(chunks, packed, packedHeadings);
            }
            if (!packed.isEmpty()) {
                packed.append(SEPARATOR);
            }
            packed.append(unit);
            if (section.heading() != null) {
                packedHeadings.add(section.heading());
            }
        }
        flush(chunks, packed, packedHeadings);
        return chunks;
    }

    private static void flush(List<RunbookChunk> chunks, StringBuilder packed, List<String> headings) {
        if (packed.isEmpty()) {
            return;
        }
        String heading = headings.isEmpty() ? null : String.join(" / ", headings);
        chunks.add(new RunbookChunk(chunks.size(), heading, packed.toString()));
        packed.setLength(0);
        headings.clear();
    }

    private List<Section> splitIntoSections(String content) {
        List<Section> sections = new ArrayList<>();
        String headingLine = null;
        String heading = null;
        StringBuilder body = new StringBuilder();
        boolean inFence = false;

        for (String line : content.split("\\R", -1)) {
            if (line.trim().startsWith("```")) {
                inFence = !inFence; // '#' lines inside ``` blocks are shell comments, not headings
            }
            Matcher m = HEADING.matcher(line);
            if (!inFence && m.matches()) {
                sections.add(new Section(headingLine, heading, body.toString()));
                headingLine = line.trim();
                heading = m.group(1).trim();
                body.setLength(0);
            } else {
                body.append(line).append('\n');
            }
        }
        sections.add(new Section(headingLine, heading, body.toString()));
        return sections;
    }

    /** Sliding window over {@code text}: windows of at most maxChars, each starting about overlapChars before the last ended. */
    private List<String> window(String text) {
        if (text.length() <= maxChars) {
            return List.of(text);
        }
        List<String> pieces = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + maxChars, text.length());
            if (end < text.length()) {
                int cut = lastWhitespaceBetween(text, start + overlapChars + 1, end);
                if (cut > 0) {
                    end = cut; // cut at whitespace so words stay whole
                }
            }
            String piece = text.substring(start, end).trim();
            if (!piece.isEmpty()) {
                pieces.add(piece);
            }
            if (end >= text.length()) {
                break;
            }
            start = nextWordStart(text, end - overlapChars, end);
        }
        return pieces;
    }

    /** Index of the last whitespace char in [from, to), or -1. Starting at from > overlap guarantees progress. */
    private static int lastWhitespaceBetween(String text, int from, int to) {
        for (int i = to; i >= from && i > 0; i--) {
            if (i < text.length() && Character.isWhitespace(text.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    /** Moves {@code pos} forward to the start of a word, never past {@code limit}. */
    private static int nextWordStart(String text, int pos, int limit) {
        while (pos > 0 && pos < limit && !Character.isWhitespace(text.charAt(pos - 1))) {
            pos++;
        }
        return pos;
    }
}
