import { HttpErrorResponse, HttpResourceRequest } from '@angular/common/http';
import { Injectable, signal } from '@angular/core';
import { errorCodeOf } from '../shared/action-error';
import { listParams } from './aml-page';

/** As ViewReason of aml-monitor: why AML staff look at something that is not their assigned case (ADR-0038). */
export const AML_VIEW_REASONS = ['CASEWORK', 'DECISION_REVIEW', 'INVESTIGATION'] as const;
export type AmlViewReason = (typeof AML_VIEW_REASONS)[number];

/**
 * Why the person looks at AML data. A list asks once per visit, and the alerts, cases and scores opened from it take
 * the reason along. It is kept in memory only: a reload asks again.
 */
@Injectable({ providedIn: 'root' })
export class AmlViews {
  readonly reason = signal<AmlViewReason | undefined>(undefined);

  /** A list is another visit, so it asks again. */
  startVisit(): void {
    this.reason.set(undefined);
  }

  /** One page of a list, and nothing before a reason is chosen. */
  list(url: string, page: number, status?: string): HttpResourceRequest | undefined {
    const reason = this.reason();
    if (reason === undefined) {
      return undefined;
    }
    return { url, params: { ...listParams(page, status), reason } };
  }

  /**
   * One alert, case or score. Without a reason it is asked for all the same: only the service knows whether the case is
   * assigned to the reader, which is reason enough.
   */
  one(url: string): HttpResourceRequest {
    return { url, params: this.params() };
  }

  params(): Record<string, string> {
    const reason = this.reason();
    return reason === undefined ? {} : { reason };
  }
}

/** Whether the service answers only once the reader says why they look. */
export function asksForReason(error: unknown): boolean {
  return error instanceof HttpErrorResponse && errorCodeOf(error) === 'VIEW_REASON_REQUIRED';
}
