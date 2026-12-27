import { HttpResourceRequest } from '@angular/common/http';
import { Money } from '../shared/money';
import { PAGE_SIZE } from '../shared/list-page';

export const ACCOUNTS_URL = '/api/v1/accounts';

/** As account-service's ViewReason: why staff look at accounts, recorded with every page (ADR-0037). */
export const VIEW_REASONS = [
  'CUSTOMER_REQUEST',
  'TRANSACTION_REVIEW',
  'COMPLAINT',
  'INVESTIGATION',
] as const;
export type ViewReason = (typeof VIEW_REASONS)[number];

/** As account-service's AccountResponse; never a TCKN. customerId is null for the bank's own funding accounts. */
export interface Account {
  readonly accountId: string;
  readonly iban: string;
  readonly accountType: string;
  readonly status: string;
  readonly holderName: string;
  readonly customerId: string | null;
  readonly balance: Money;
  readonly openedAt: string;
}

/** As AccountPageResponse: newest first. */
export interface AccountPage {
  readonly accounts: readonly Account[];
  readonly page: number;
  readonly size: number;
  readonly totalAccounts: number;
}

export function accountPageRequest(page: number, reason: ViewReason): HttpResourceRequest {
  return { url: ACCOUNTS_URL, params: { page, size: PAGE_SIZE, reason } };
}
