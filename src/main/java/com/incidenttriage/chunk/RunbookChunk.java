package com.incidenttriage.chunk;

/**
 * @param index   position of the chunk in the runbook, starting at 0
 * @param heading section title without '#' marks, or null for text before the first heading / plain text
 * @param text    what gets embedded: the heading line (if any) followed by a piece of the section body
 */
public record RunbookChunk(int index, String heading, String text) {
}
