import { HttpErrorResponse } from '@angular/common/http';

/**
 * The message to show for a failed HTTP call: the `detail` of the backend's Problem Details
 * (RFC 9457); for an error the backend did not map (Spring's default error body), its `error`
 * or `message`; else the HTTP client's own message; else the fallback.
 */
export function backendErrorMessageOf(httpError: HttpErrorResponse | any, fallbackMessage: string): string {
  return httpError?.error?.detail ?? httpError?.error?.error ?? httpError?.error?.message ?? httpError?.message ?? fallbackMessage;
}

/**
 * The message of a failed call, as the data matching pages show it: the `detail` of the backend's
 * Problem Details; else a text body; else "The backend is not reachable." (status 0); else the
 * HTTP status and its text; for anything else than an HTTP error, its text.
 */
export function backendErrorMessageOrHttpStatusOf(error: unknown): string {
  if (error instanceof HttpErrorResponse) {
    if (error.error && typeof error.error === 'object' && error.error.detail) return error.error.detail;
    if (typeof error.error === 'string' && error.error) return error.error;
    if (error.status === 0) return 'The backend is not reachable.';
    return `${error.status} ${error.statusText}`;
  }
  return String(error);
}
