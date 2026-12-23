import { Alert } from './alert';
import { AML_URL } from './aml-page';

export const CASES_URL = `${AML_URL}/cases`;

export const CASE_STATUSES = ['OPEN', 'UNDER_REVIEW', 'PENDING_CLOSURE', 'CLOSED'] as const;
export type CaseStatus = (typeof CASE_STATUSES)[number];

/** Each closure reason belongs to one outcome (ADR-0032), so choosing the reason chooses the outcome. */
export const CLOSURE_REASONS = {
  EXPECTED_ACTIVITY: 'FALSE_POSITIVE',
  NOT_THE_LISTED_PARTY: 'FALSE_POSITIVE',
  DATA_ERROR: 'FALSE_POSITIVE',
  SOURCE_OF_FUNDS_DOCUMENTED: 'TRUE_POSITIVE_NO_REPORT',
  PURPOSE_DOCUMENTED: 'TRUE_POSITIVE_NO_REPORT',
  UNEXPLAINED_ACTIVITY: 'STR_DRAFTED',
  LISTED_PARTY: 'STR_DRAFTED',
} as const;
export type ClosureReason = keyof typeof CLOSURE_REASONS;

export const RETURN_REASONS = [
  'INSUFFICIENT_EVIDENCE',
  'WRONG_OUTCOME',
  'MORE_ALERTS_TO_EXAMINE',
] as const;

export interface Closure {
  readonly outcome: string;
  readonly reasonCode: string;
  readonly proposedBy: string;
  readonly proposedAt: string;
  readonly closedBy: string | null;
  readonly closedAt: string | null;
}

export interface AmlCase {
  readonly caseId: string;
  readonly accountId: string;
  readonly customerId: string | null;
  readonly status: CaseStatus;
  readonly version: number;
  readonly openedBy: string;
  readonly openedAt: string;
  readonly assignedTo: string | null;
  readonly closure: Closure | null;
}

export interface CaseStep {
  readonly number: number;
  readonly action: string;
  readonly actor: string;
  readonly at: string;
  readonly alertIds: readonly string[];
  readonly reasonCode: string | null;
}

export interface CaseFile {
  readonly summary: AmlCase;
  readonly steps: readonly CaseStep[];
}

export interface CaseNotes {
  readonly caseId: string;
  readonly notes: readonly { readonly step: number; readonly note: string }[];
}

export interface ReportDraft {
  readonly notice: string;
  readonly status: string;
  readonly reasonCode: string;
  readonly activityFrom: string;
  readonly activityUntil: string;
  readonly draftedBy: string;
  readonly draftedAt: string;
  readonly approvedBy: string | null;
  readonly approvedAt: string | null;
  readonly alerts: readonly Alert[];
}
