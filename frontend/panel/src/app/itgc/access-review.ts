import { StaffRole } from '../auth/staff-role';
import { NoteLimits } from '../shared/reason-form';

/** The access review campaign as the ITGC API answers it (ADR-0033). */
export const ACCESS_REVIEWS_URL = '/api/v1/itgc/access-reviews';

/** As itgc-controls' ReviewReason. */
export const REASON_LIMITS: NoteLimits = { minLength: 10, maxLength: 500 };

export type ReviewStatus = 'OPEN' | 'COMPLETED' | 'SUPERSEDED';
export type ReviewVerdict = 'KEEP' | 'REMOVE';

export interface AccessReviewSummary {
  readonly id: string;
  readonly openedBy: string;
  readonly openedAt: string;
  readonly status: ReviewStatus;
  readonly accountCount: number;
  readonly decidedCount: number;
  readonly removalCount: number;
}

export interface AccessDecision {
  readonly verdict: ReviewVerdict;
  readonly reason: string;
  readonly decidedBy: string;
  readonly decidedAt: string;
}

/** An account as it was when the review was opened; employee and title are null if it is nobody's. */
export interface ReviewedAccount {
  readonly accountId: string;
  readonly login: string;
  readonly enabled: boolean;
  readonly realmRoles: readonly string[];
  readonly employeeId: string | null;
  readonly title: string | null;
  readonly decision: AccessDecision | null;
}

export interface AccessReview {
  readonly id: string;
  readonly status: ReviewStatus;
  readonly openedBy: string;
  readonly openedAt: string;
  readonly accounts: readonly ReviewedAccount[];
}

/** Whose decision an account is: a control reviewer's access is for information security, every other for them. */
function dutyOn(account: ReviewedAccount): StaffRole {
  return account.realmRoles.includes('ITGC_REVIEWER') ? 'INFOSEC_OFFICER' : 'ITGC_REVIEWER';
}

/**
 * The accounts to offer a person for a decision: undecided, theirs by duty, and never an account of their own. The
 * service decides again; this only spares them what it would refuse.
 */
export function accountsFor(
  review: AccessReview,
  myAccountId: string | undefined,
  roles: readonly StaffRole[],
): ReviewedAccount[] {
  const me = review.accounts.find((account) => account.accountId === myAccountId);
  if (review.status !== 'OPEN' || me === undefined || me.employeeId === null) {
    return [];
  }
  return review.accounts.filter(
    (account) =>
      account.decision === null &&
      account.accountId !== me.accountId &&
      account.employeeId !== me.employeeId &&
      roles.includes(dutyOn(account)),
  );
}
