import { Money } from '../shared/money';
import { AML_URL } from './aml-page';

export const ALERTS_URL = `${AML_URL}/alerts`;
export const DISMISSAL_REVIEWS_URL = `${AML_URL}/dismissal-reviews`;

/** aml-monitor's AlertStatus: derived from the decisions about an alert (ADR-0032). */
export const ALERT_STATUSES = ['NEW', 'DISMISSED', 'IN_CASE'] as const;
export type AlertStatus = (typeof ALERT_STATUSES)[number];

export const DISMISSAL_REASONS = [
  'EXPECTED_ACTIVITY',
  'KNOWN_COUNTERPARTY',
  'ALREADY_REVIEWED',
  'DATA_ERROR',
] as const;

/** Why somebody opens personal data; the opening and its reason go into the audit trail (ADR-0030). */
export const REVEAL_REASONS = ['DECISION_REVIEW', 'AUDIT_SAMPLING', 'INVESTIGATION'] as const;

export interface AlertSummary {
  readonly alertId: string;
  readonly status: AlertStatus;
  readonly ruleId: string;
  readonly ruleVersion: number;
  readonly accountId: string;
  /** Null until the account's opening has reached aml-monitor. */
  readonly customerId: string | null;
  readonly score: string;
  readonly transferCount: number;
  readonly totalAmount: Money;
  readonly detectedAt: string;
  readonly caseId: string | null;
}

export type PartyState = 'PENDING' | 'KEPT' | 'ERASED' | 'UNAVAILABLE';

/** Who a transfer was between: masked, or in full as the answer to a recorded opening. */
export interface TransferParties {
  readonly transferId: string;
  readonly state: PartyState;
  readonly sourceIban: string | null;
  readonly targetIban: string | null;
  readonly beneficiaryName: string | null;
}

export interface SanctionsMatch {
  readonly listSource: string;
  readonly listEntryId: string;
  readonly listVersionId: string;
  readonly similarity: string;
}

export interface Dismissal {
  readonly alertId: string;
  readonly reasonCode: string;
  readonly dismissedBy: string;
  readonly dismissedAt: string;
  readonly verdict: string | null;
  readonly reviewedBy: string | null;
  readonly reviewedAt: string | null;
}

export interface Alert {
  readonly summary: AlertSummary;
  readonly parameterDigest: string;
  readonly windowFrom: string;
  readonly windowUntil: string;
  readonly thresholdAmount: Money;
  readonly triggeringEventIds: readonly string[];
  readonly transferIds: readonly string[];
  readonly parties: readonly TransferParties[];
  readonly sanctionsMatch: SanctionsMatch | null;
  readonly dismissal: Dismissal | null;
}

export interface DismissalToReview {
  readonly alert: AlertSummary;
  readonly dismissal: Dismissal | null;
}

/** Why there are no parties to show; undefined when they are kept. */
const MISSING_PARTIES: Readonly<Record<PartyState, string | undefined>> = {
  KEPT: undefined,
  PENDING: 'Not kept yet; they follow within minutes.',
  ERASED: 'The retention period for personal data has ended; the parties were erased.',
  UNAVAILABLE: 'The parties were never captured.',
};

export function missingPartiesText(state: PartyState): string | undefined {
  return MISSING_PARTIES[state];
}
