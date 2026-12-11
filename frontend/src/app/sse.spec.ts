import { parseSse } from './sse';

describe('parseSse', () => {
  it('reads complete events and keeps the unfinished tail', () => {
    const { events, rest } = parseSse(
      'event:status\ndata:{"step":"generating"}\n\nevent:token\ndata:{"text":"{\\"a\\""}\n\nevent:tok',
    );
    expect(events).toEqual([
      { event: 'status', data: { step: 'generating' } },
      { event: 'token', data: { text: '{"a"' } },
    ]);
    expect(rest).toBe('event:tok');
  });

  it('handles CRLF line endings and data lines with a leading space', () => {
    const { events } = parseSse('event: result\r\ndata: {"ok":true}\r\n\r\n');
    expect(events).toEqual([{ event: 'result', data: { ok: true } }]);
  });

  it('skips malformed events', () => {
    const { events } = parseSse('event:x\ndata:not json\n\nevent:y\ndata:{"n":1}\n\n');
    expect(events).toEqual([{ event: 'y', data: { n: 1 } }]);
  });
});
