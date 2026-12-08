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

export function describeActionError(error: unknown): ActionError {
  if (!(error instanceof HttpErrorResponse)) {
    return { message: 'The action failed in the panel; nothing was sent.', outcomeUnknown: false };
  }
  const code = errorCodeOf(error);
  const outcomeUnknown =
    error.status === 0 ||
    error.status >= SERVER_ERROR ||
    (error.status === CONFLICT && code === 'IDEMPOTENCY_REQUEST_IN_PROGRESS');
  const reason = code === undefined ? undefined : REASONS[code];
  return { message: reason ?? fallbackMessage(error.status, code), outcomeUnknown };
}

function fallbackMessage(status: number, code: string | undefined): string {
  if (status === 0) {
    return 'The gateway could not be reached; the outcome is unknown. Try again: it will not be done twice.';
  }
  if (status >= SERVER_ERROR) {
    return `No answer from the service (HTTP ${status}); the outcome is unknown. Try again: it will not be done twice.`;
  }
  if (status === 403) {
    return 'Your roles do not allow this action.';
  }
  if (status === 429) {
    return 'Too many requests. Try again in a moment.';
  }
  return `The action was refused (HTTP ${status}${code === undefined ? '' : `, ${code}`}).`;
}

function errorCodeOf(error: HttpErrorResponse): string | undefined {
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
