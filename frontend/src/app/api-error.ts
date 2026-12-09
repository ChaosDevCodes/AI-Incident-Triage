import { HttpErrorResponse } from '@angular/common/http';

/** The JSON shape every backend error has (see ApiError.java). */
interface BackendError {
  status?: number;
  message?: string;
  requestId?: string;
  fieldErrors?: Record<string, string>;
}

/**
 * Turns any failed HTTP call into one readable sentence for the screen. Keeps the request id because it lets you find
 * the matching lines in the backend log.
 */
export function describeError(err: unknown): string {
  if (!(err instanceof HttpErrorResponse)) {
    return 'Something unexpected went wrong.';
  }
  if (err.status === 0) {
    // The browser got no HTTP response at all: server down, wrong URL, or a blocked cross-origin call.
    return 'Cannot reach the API. Is the backend running on http://localhost:8080?';
  }
  const body = err.error as BackendError | string | null;
  if (body && typeof body === 'object' && body.message) {
    let text = body.message;
    if (body.fieldErrors) {
      const fields = Object.entries(body.fieldErrors).map(([field, msg]) => `${field}: ${msg}`);
      text += ` (${fields.join('; ')})`;
    }
    return body.requestId ? `${text} [request ${body.requestId}]` : text;
  }
  return `The request failed with status ${err.status}.`;
}
