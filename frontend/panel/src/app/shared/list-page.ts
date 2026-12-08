import { HttpErrorResponse } from '@angular/common/http';

/** Rows per page in every list; the services accept up to 100. */
export const PAGE_SIZE = 20;

/** The page number from the address bar: a whole number from 0, anything else is the first page. */
export function pageNumberFrom(raw: string | undefined): number {
  return raw !== undefined && /^\d{1,6}$/.test(raw) ? Number(raw) : 0;
}

export function pageCount(totalItems: number, size: number): number {
  return Math.max(1, Math.ceil(totalItems / size));
}

/** What the person is told when a list cannot be loaded; never the response body. */
export function describeLoadError(error: unknown): string {
  if (!(error instanceof HttpErrorResponse)) {
    return 'The list could not be loaded.';
  }
  switch (error.status) {
    case 0:
      return 'The gateway could not be reached. Try again in a moment.';
    case 403:
      return 'Your roles do not allow this list.';
    case 429:
      return 'Too many requests. Try again in a moment.';
    default:
      return `The list could not be loaded (HTTP ${error.status}).`;
  }
}
