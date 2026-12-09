import { HttpErrorResponse } from '@angular/common/http';
import { describeError } from './api-error';

describe('describeError', () => {
  it('explains that the API is unreachable when the browser got no response (status 0)', () => {
    const msg = describeError(new HttpErrorResponse({ status: 0, error: new ProgressEvent('error') }));
    expect(msg).toContain('Cannot reach the API');
  });

  it('uses the message of the backend error shape and appends the request id', () => {
    const msg = describeError(
      new HttpErrorResponse({
        status: 502,
        error: { status: 502, error: 'Bad Gateway', message: 'The language model did not return a valid triage answer', requestId: 'req-1' },
      }),
    );
    expect(msg).toContain('The language model did not return a valid triage answer');
    expect(msg).toContain('req-1');
  });

  it('lists field errors for validation failures', () => {
    const msg = describeError(
      new HttpErrorResponse({
        status: 400,
        error: { status: 400, message: 'Validation failed', fieldErrors: { title: 'must not be blank', service: 'size must be at most 100' } },
      }),
    );
    expect(msg).toContain('title: must not be blank');
    expect(msg).toContain('service: size must be at most 100');
  });

  it('falls back to a generic message when the body is not the backend error shape', () => {
    const msg = describeError(new HttpErrorResponse({ status: 500, error: '<html>oops</html>' }));
    expect(msg).toContain('500');
  });
});
