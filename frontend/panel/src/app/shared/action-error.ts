import { HttpErrorResponse } from '@angular/common/http';

/** Why the service refused an action, in words; the response's own text is never shown (it is not for people). */
const REASONS: Readonly<Record<string, string>> = {
  MAKER_CANNOT_APPROVE: 'The person who requested the transfer cannot approve it.',
  MAKER_CANNOT_REJECT: 'The person who requested the transfer cannot reject it.',
  APPROVAL_EXPIRED: 'The approval period has passed; the transfer has failed.',
  INVALID_STATE_TRANSITION: 'The transfer no longer waits for a decision.',
  INVALID_REVERSAL_TRANSITION: 'The reversal no longer waits for a decision.',
  REQUESTER_CANNOT_DECIDE_REVERSAL: 'The person who requested the reversal cannot decide it.',
  ORIGINAL_CHECKER_CANNOT_DECIDE_REVERSAL: "The transfer's checker cannot decide its reversal.",
  TRANSFER_NOT_REVERSIBLE: 'Only a posted transfer can be reversed.',
  REVERSAL_ALREADY_ACTIVE: 'The transfer already has a reversal waiting or in progress.',
  REVERSAL_WINDOW_CLOSED: 'The transfer was posted too long ago to be reversed.',
  TRANSFER_NOT_FOUND: 'The transfer no longer exists or is not visible to you.',
  REVERSAL_NOT_FOUND: 'The reversal no longer exists or is not visible to you.',
  ALERT_ALREADY_DISMISSED: 'The alert has already been dismissed.',
  ALERT_ALREADY_IN_CASE: 'The alert is already in a case.',
  ALERT_NOT_FOUND: 'The alert does not exist.',
  ALERT_OF_OTHER_CUSTOMER: "The alert is on an account that is not known to be this customer's.",
  CASE_ALREADY_ASSIGNED: 'The case is already assigned to you.',
  CASE_CHANGED: 'The case has changed since you opened it. Look at it again before you decide.',
  CASE_NOT_ASSIGNED_TO_YOU:
    'Only the analyst the case is assigned to, or a supervisor, can do this.',
  CASE_NOT_FOUND: 'The case does not exist.',
  CASE_NOT_UNDER_REVIEW: 'The case is not under review.',
  CASE_NOT_WORKED_ON: 'The case waits for approval or is closed; nothing can be added to it.',
  CASE_SELF_APPROVAL: 'Someone who has worked on the case cannot decide on its closure.',
  CUSTOMER_HAS_UNDECIDED_ALERTS:
    'The customer has alerts nobody has decided on, listed below. Send the case back, or have them decided first.',
  DISMISSAL_ALREADY_REVIEWED: 'The dismissal has already been reviewed.',
  DISMISSAL_OVERTURNED: 'The dismissal was overturned; the alert can only go into a case.',
  DISMISSAL_SELF_REVIEW: 'The analyst who dismissed the alert cannot review the dismissal.',
  EVIDENCE_PACK_NOT_FOUND:
    'The case has no evidence pack: it is not closed, or was closed before packs were made.',
  NO_CLOSURE_PROPOSED: 'The case no longer waits for a decision.',
  NOTE_NAMES_PARTY:
    'The note names a party. Write “the customer” or “the beneficiary” instead and try again.',
  NOTE_NAMES_PERSONAL_NUMBER: 'The note contains an IBAN or a TCKN. Remove it and try again.',
  PARTIES_NOT_KEPT: 'The parties of this transfer are not kept.',
  SANCTIONS_ALERT_NEEDS_CASE: 'A sanctions alert is closed only through a case.',
  VIEW_REASON_REQUIRED: 'Reload the page and say why you look at it; nothing was opened.',
  WHITELIST_ENTRY_ALREADY_OPEN: 'The match already has a whitelist entry, proposed or in force.',
  WHITELIST_ENTRY_NOT_IN_FORCE: 'The whitelist entry is not in force.',
  WHITELIST_ENTRY_NOT_PROPOSED: 'The whitelist entry no longer waits for a decision.',
  WHITELIST_NOTE_ERASED: 'The note was erased when its retention period ended.',
  WHITELIST_SELF_DECISION: 'The analyst who proposed the entry cannot decide on it.',
  WHITELIST_VALIDITY_TOO_LONG: 'The entry would apply for longer than is allowed.',
  ACCESS_REVIEW_NOT_FOUND: 'The access review does not exist.',
  ACCESS_REVIEW_SUPERSEDED: 'A newer access review has replaced this one.',
  ACCOUNT_NOT_IN_REVIEW: 'The account is not in this access review.',
  ALREADY_DECIDED: 'The account is already decided; only a new review decides on it again.',
  CONTROL_REVIEWER_REQUIRED:
    'Only a control reviewer, at the opening of the review and now, decides on this account.',
  INDEPENDENT_APPROVAL_REQUIRED:
    "Only information security, at the opening of the review and now, decides on a control reviewer's access.",
  INVALID_REASON:
    'The reason is too short or too long, or contains a long number. Change it and try again.',
  OWN_ACCESS: 'Nobody decides on their own access, whichever of their accounts it is.',
  REVIEWER_NOT_IN_REVIEW:
    'You are no employee in this review, so nobody can tell whose access is your own.',
  CONCURRENT_MODIFICATION: 'Someone else changed it at the same time. Reload and try again.',
  IDEMPOTENCY_KEY_REUSED:
    'An earlier attempt with other details is on record. Reload the list to see its outcome.',
  IDEMPOTENCY_REQUEST_IN_PROGRESS: 'The same action is still running. Try again in a moment.',
  ACCOUNT_SERVICE_UNAVAILABLE:
    'The ledger could not be reached; nothing was done. Try again later.',
  IDEMPOTENCY_STORE_UNAVAILABLE:
    'The service cannot accept changes right now; nothing was done. Try again later.',
};

const SERVER_ERROR = 500;
const CONFLICT = 409;

/** What became of an action, in words; done is false when the service refused it or its outcome is unknown. */
export interface ActionResult {
  readonly done: boolean;
  readonly message: string;
}

export interface ActionError {
  readonly message: string;
  /** True when the outcome is unknown, so a retry must send the same Idempotency-Key. */
  readonly outcomeUnknown: boolean;
}

/** @param advice what to do when the outcome is unknown; the default fits calls that send an Idempotency-Key */
export function describeActionError(
  error: unknown,
  advice = 'Try again: it will not be done twice.',
): ActionError {
  if (!(error instanceof HttpErrorResponse)) {
    return { message: 'The action failed in the panel; nothing was sent.', outcomeUnknown: false };
  }
  const code = errorCodeOf(error);
  const outcomeUnknown =
    error.status === 0 ||
    error.status >= SERVER_ERROR ||
    (error.status === CONFLICT && code === 'IDEMPOTENCY_REQUEST_IN_PROGRESS');
  const reason = code === undefined ? undefined : REASONS[code];
  return { message: reason ?? fallbackMessage(error.status, code, advice), outcomeUnknown };
}

function fallbackMessage(status: number, code: string | undefined, advice: string): string {
  if (status === 0) {
    return `The gateway could not be reached; the outcome is unknown. ${advice}`;
  }
  if (status >= SERVER_ERROR) {
    return `No answer from the service (HTTP ${status}); the outcome is unknown. ${advice}`;
  }
  if (status === 403) {
    return 'Your roles do not allow this action.';
  }
  if (status === 429) {
    return 'Too many requests. Try again in a moment.';
  }
  return `The action was refused (HTTP ${status}${code === undefined ? '' : `, ${code}`}).`;
}

/** The service's code for a refusal, if it sent one. */
export function errorCodeOf(error: HttpErrorResponse): string | undefined {
  const body: unknown = error.error;
  if (
    typeof body === 'object' &&
    body !== null &&
    'errorCode' in body &&
    typeof body.errorCode === 'string'
  ) {
    return /^[A-Z_]{1,64}$/.test(body.errorCode) ? body.errorCode : undefined;
  }
  return undefined;
}
