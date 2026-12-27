import { HttpResourceRequest } from '@angular/common/http';
import { Money } from '../shared/money';
import { PAGE_SIZE } from '../shared/list-page';
import { ViewReason } from '../shared/view-reason';

export const REVERSALS_URL = '/api/v1/reversals';

/** transfer-service's ReversalStatus (ADR-0016). */
export const REVERSAL_STATUSES = ['PENDING_APPROVAL', 'APPROVED', 'POSTED', 'REJECTED'] as const;
export type ReversalStatus = (typeof REVERSAL_STATUSES)[number];

/** The fixed reason codes; a reversal never carries free text, so no personal data travels with it (ADR-0016). */
export const REVERSAL_REASONS = [
  'DUPLICATE_TRANSFER',
  'WRONG_AMOUNT',
  'WRONG_BENEFICIARY',
  'FRAUD_SUSPECTED',
  'CUSTOMER_REQUEST',
] as const;
export type ReversalReason = (typeof REVERSAL_REASONS)[number];

/** As transfer-service's ReversalResponse: staff only. */
export interface Reversal {
  readonly reversalId: string;
  readonly transferId: string;
  readonly status: string;
  readonly reasonCode: string;
  readonly amount: Money;
  readonly requesterUserId: string;
  readonly checkerUserId: string | null;
  readonly rejectionCode: string | null;
  readonly requestedAt: string;
  readonly approvedAt: string | null;
  readonly postedAt: string | null;
  readonly rejectedAt: string | null;
}

/** As ReversalPageResponse: newest first. */
export interface ReversalPage {
  readonly reversals: readonly Reversal[];
  readonly page: number;
  readonly size: number;
  readonly totalReversals: number;
}

export function reversalStatusFrom(raw: string | undefined): ReversalStatus | undefined {
  return REVERSAL_STATUSES.find((status) => status === raw);
}

export function reversalPageRequest(
  page: number,
  status: ReversalStatus | undefined,
  reason: ViewReason,
): HttpResourceRequest {
  const params: Record<string, string | number> = { page, size: PAGE_SIZE, reason };
  if (status !== undefined) {
    params['status'] = status;
  }
  return { url: REVERSALS_URL, params };
}
