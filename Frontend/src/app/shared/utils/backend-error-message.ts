import { HttpErrorResponse } from '@angular/common/http';

/**
 * The message to show for a failed call, the same on every page:
 * - the `detail` of the backend's Problem Details (RFC 9457);
 * - else a non-empty text body;
 * - else "The backend is not reachable." when no answer came (status 0);
 * - else the fallback, which says what failed, followed by the HTTP status.
 * For an error that is not an HTTP error: its message, else the fallback.
 */
export function backendErrorMessageOf(error: unknown, fallbackMessage: string): string {
  if (error instanceof HttpErrorResponse) {
    if (error.error && typeof error.error === 'object' && error.error.detail) return error.error.detail;
    if (typeof error.error === 'string' && error.error) return error.error;
    if (error.status === 0) return 'The backend is not reachable.';
    return `${fallbackMessage} (HTTP ${error.status})`;
  }
  if (error instanceof Error && error.message) return error.message;
  return fallbackMessage;
}
