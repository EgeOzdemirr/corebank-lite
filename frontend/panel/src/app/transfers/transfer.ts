import { HttpResourceRequest } from '@angular/common/http';
import { Money } from '../shared/money';
import { PAGE_SIZE } from '../shared/list-page';
import { ViewReason } from '../shared/view-reason';

export const TRANSFERS_URL = '/api/v1/transfers';

/** The statuses a recorded transfer can be listed in (transfer-service's TransferStatus, ADR-0005, ADR-0016). */
export const TRANSFER_STATUSES = [
  'PENDING_APPROVAL',
  'APPROVED',
  'POSTED',
  'FAILED',
  'REVERSED',
] as const;

export type TransferStatus = (typeof TRANSFER_STATUSES)[number];

export interface TransferAccount {
  readonly accountId: string;
  readonly iban: string;
}

/** As transfer-service's TransferResponse. */
export interface Transfer {
  readonly transferId: string;
  readonly status: string;
  readonly approvalRequired: boolean;
  readonly source: TransferAccount;
  readonly target: TransferAccount;
  readonly beneficiaryName: string;
  readonly amount: Money;
  readonly channel: string;
  readonly makerUserId: string;
  readonly checkerUserId: string | null;
  readonly failureCode: string | null;
  readonly requestedAt: string;
  readonly approvedAt: string | null;
  readonly postedAt: string | null;
  readonly failedAt: string | null;
}

/** As TransferPageResponse: newest first. */
export interface TransferPage {
  readonly transfers: readonly Transfer[];
  readonly page: number;
  readonly size: number;
  readonly totalTransfers: number;
}

/** The status filter from the address bar; anything that is not a status means every transfer. */
export function transferStatusFrom(raw: string | undefined): TransferStatus | undefined {
  return TRANSFER_STATUSES.find((status) => status === raw);
}

export function transferPageRequest(
  page: number,
  status: TransferStatus | undefined,
  reason: ViewReason,
): HttpResourceRequest {
  const params: Record<string, string | number> = { page, size: PAGE_SIZE, reason };
  if (status !== undefined) {
    params['status'] = status;
  }
  return { url: TRANSFERS_URL, params };
}
