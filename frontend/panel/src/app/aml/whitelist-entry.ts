import { AML_URL } from './aml-page';

export const WHITELIST_URL = `${AML_URL}/sanctions-whitelist`;

export const WHITELIST_STATUSES = ['PROPOSED', 'APPROVED', 'REJECTED', 'REVOKED'] as const;
export type WhitelistStatus = (typeof WHITELIST_STATUSES)[number];

export const WHITELIST_REASONS = [
  'DIFFERENT_NAME',
  'DIFFERENT_BIRTH_DATE',
  'DIFFERENT_NATIONALITY',
  'DIFFERENT_IDENTITY_DOCUMENT',
  'DIFFERENT_PARTY_TYPE',
] as const;

export interface WhitelistEntry {
  readonly whitelistEntryId: string;
  readonly accountId: string;
  readonly listSource: string;
  readonly listEntryId: string;
  readonly alertId: string;
  readonly reasonCode: string;
  readonly validityDays: number;
  readonly status: WhitelistStatus;
  readonly proposedBy: string;
  readonly proposedAt: string;
  readonly decidedBy: string | null;
  readonly revokedBy: string | null;
  readonly endsAt: string | null;
}

/** As WhitelistPageResponse: the entry proposed first at the top. */
export interface WhitelistPageOfEntries {
  readonly entries: readonly WhitelistEntry[];
  readonly page: number;
  readonly size: number;
  readonly totalEntries: number;
}
