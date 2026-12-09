import { HttpErrorResponse } from '@angular/common/http';

/**
 * The message to show for a failed HTTP call: the `detail` of the backend's Problem Details
 * (RFC 9457); for an error the backend did not map (Spring's default error body), its `error`
 * or `message`; else the HTTP client's own message; else the fallback.
 */
export function backendErrorMessageOf(httpError: HttpErrorResponse | any, fallbackMessage: string): string {
  return httpError?.error?.detail ?? httpError?.error?.error ?? httpError?.error?.message ?? httpError?.message ?? fallbackMessage;
}
