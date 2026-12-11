/** One Server-Sent Event: its name and the parsed JSON payload. */
export interface SseEvent {
  event: string;
  data: unknown;
}

/**
 * Splits a growing text buffer into complete SSE events. Returns the events found and the unfinished remainder,
 * to be prepended to the next chunk. Events are separated by a blank line; only "event:" and "data:" lines are read.
 */
export function parseSse(buffer: string): { events: SseEvent[]; rest: string } {
  const normalized = buffer.replace(/\r\n/g, '\n');
  const blocks = normalized.split('\n\n');
  const rest = blocks.pop() ?? '';
  const events: SseEvent[] = [];
  for (const block of blocks) {
    let event = 'message';
    const data: string[] = [];
    for (const line of block.split('\n')) {
      if (line.startsWith('event:')) event = line.slice(6).trim();
      else if (line.startsWith('data:')) data.push(line.slice(5).replace(/^ /, ''));
    }
    if (data.length === 0) continue;
    try {
      events.push({ event, data: JSON.parse(data.join('\n')) });
    } catch {
      // a malformed event is skipped rather than ending the whole stream
    }
  }
  return { events, rest };
}
