import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ActionResult, describeActionError } from '../shared/action-error';
import { IdempotencyKeys } from '../shared/idempotency-keys';
import { Reversal, ReversalReason } from '../reversals/reversal';
import { Transfer, TRANSFERS_URL } from './transfer';

const IDEMPOTENCY_KEY_HEADER = 'Idempotency-Key';

/**
 * The staff actions on transfers and reversals (ADR-0005, ADR-0016). Every answer is read for its status: an approval
 * answered 200 can still be FAILED, and 202 means the outcome is not known yet.
 */
@Injectable({ providedIn: 'root' })
export class TransferDecisions {
  private readonly http = inject(HttpClient);
  private readonly keys = inject(IdempotencyKeys);

  approveTransfer(transferId: string): Promise<ActionResult> {
    return this.send<Transfer>(
      `approve-transfer:${transferId}`,
      `${TRANSFERS_URL}/${transferId}/approval`,
      null,
      transferOutcome,
    );
  }

  rejectTransfer(transferId: string): Promise<ActionResult> {
    return this.send<Transfer>(
      `reject-transfer:${transferId}`,
      `${TRANSFERS_URL}/${transferId}/rejection`,
      null,
      transferOutcome,
    );
  }

  requestReversal(transferId: string, reasonCode: ReversalReason): Promise<ActionResult> {
    return this.send<Reversal>(
      `request-reversal:${transferId}`,
      `${TRANSFERS_URL}/${transferId}/reversals`,
      { reasonCode },
      () => 'Reversal requested. It waits for a checker; nothing has moved yet.',
    );
  }

  approveReversal(reversal: Reversal): Promise<ActionResult> {
    return this.send<Reversal>(
      `approve-reversal:${reversal.reversalId}`,
      `${reversalUrl(reversal)}/approval`,
      null,
      reversalOutcome,
    );
  }

  rejectReversal(reversal: Reversal): Promise<ActionResult> {
    return this.send<Reversal>(
      `reject-reversal:${reversal.reversalId}`,
      `${reversalUrl(reversal)}/rejection`,
      null,
      reversalOutcome,
    );
  }

  private async send<T>(
    action: string,
    url: string,
    body: object | null,
    outcome: (answer: T) => string,
  ): Promise<ActionResult> {
    const headers = { [IDEMPOTENCY_KEY_HEADER]: this.keys.keyFor(action) };
    try {
      const answer = await firstValueFrom(this.http.post<T>(url, body, { headers }));
      this.keys.settle(action);
      return { done: true, message: outcome(answer) };
    } catch (error: unknown) {
      const failure = describeActionError(error);
      if (!failure.outcomeUnknown) {
        this.keys.settle(action);
      }
      return { done: false, message: failure.message };
    }
  }
}

function reversalUrl(reversal: Reversal): string {
  return `${TRANSFERS_URL}/${reversal.transferId}/reversals/${reversal.reversalId}`;
}

export function transferOutcome(transfer: Transfer): string {
  switch (transfer.status) {
    case 'POSTED':
      return 'Approved and posted: the money has moved.';
    case 'APPROVED':
      return 'Approved. The posting outcome is not known yet; the transfer is completed automatically.';
    case 'FAILED':
      return `The transfer is FAILED (${transfer.failureCode ?? 'no reason given'}).`;
    default:
      return `The transfer is now ${transfer.status}.`;
  }
}

export function reversalOutcome(reversal: Reversal): string {
  switch (reversal.status) {
    case 'POSTED':
      return 'Reversal approved and posted: the money has moved back and the transfer is REVERSED.';
    case 'APPROVED':
      return 'Reversal approved. The posting outcome is not known yet; it is completed automatically.';
    case 'REJECTED':
      return `The reversal is REJECTED (${reversal.rejectionCode ?? 'no reason given'}).`;
    default:
      return `The reversal is now ${reversal.status}.`;
  }
}
