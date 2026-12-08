import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Reversal } from '../reversals/reversal';
import { reversalOutcome, TransferDecisions, transferOutcome } from './transfer-decisions';
import { Transfer } from './transfer';

const TRANSFER_ID = '0b6b5f0e-0000-4000-8000-000000000001';
const APPROVAL_URL = `/api/v1/transfers/${TRANSFER_ID}/approval`;

describe('TransferDecisions', () => {
  let decisions: TransferDecisions;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    decisions = TestBed.inject(TransferDecisions);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function approveAnswered(
    status: number,
    body: object | null,
  ): Promise<{ key: string | null; message: string }> {
    const result = decisions.approveTransfer(TRANSFER_ID);
    const request = http.expectOne({ method: 'POST', url: APPROVAL_URL });
    request.flush(body, { status, statusText: 'Answer' });
    return { key: request.request.headers.get('Idempotency-Key'), message: (await result).message };
  }

  it('reads the status of a 200: an approval can end in FAILED', async () => {
    const answer = await approveAnswered(200, {
      status: 'FAILED',
      failureCode: 'INSUFFICIENT_FUNDS',
    });

    expect(answer.message).toBe('The transfer is FAILED (INSUFFICIENT_FUNDS).');
  });

  it('sends the same key again after an unknown outcome, so the service cannot approve twice', async () => {
    const first = await approveAnswered(502, null);
    const second = await approveAnswered(202, { status: 'APPROVED' });

    expect(first.key).toBeTruthy();
    expect(second.key).toBe(first.key);
    expect(second.message).toContain('The posting outcome is not known yet');
  });

  it('uses a new key once the service has answered for good', async () => {
    const refused = await approveAnswered(409, { errorCode: 'INVALID_STATE_TRANSITION' });
    const again = await approveAnswered(409, { errorCode: 'INVALID_STATE_TRANSITION' });

    expect(refused.message).toBe('The transfer no longer waits for a decision.');
    expect(again.key).not.toBe(refused.key);
  });

  it('rejects at the rejection address', async () => {
    const result = decisions.rejectTransfer(TRANSFER_ID);
    http
      .expectOne({ method: 'POST', url: `/api/v1/transfers/${TRANSFER_ID}/rejection` })
      .flush({ status: 'FAILED', failureCode: 'REJECTED_BY_CHECKER' });

    expect((await result).message).toBe('The transfer is FAILED (REJECTED_BY_CHECKER).');
  });

  it('requests a reversal with the reason code only', async () => {
    const result = decisions.requestReversal(TRANSFER_ID, 'DUPLICATE_TRANSFER');
    const request = http.expectOne({
      method: 'POST',
      url: `/api/v1/transfers/${TRANSFER_ID}/reversals`,
    });
    expect(request.request.body).toEqual({ reasonCode: 'DUPLICATE_TRANSFER' });
    request.flush({ status: 'PENDING_APPROVAL' }, { status: 201, statusText: 'Created' });

    expect(await result).toEqual({
      done: true,
      message: 'Reversal requested. It waits for a checker; nothing has moved yet.',
    });
  });

  it("decides a reversal at its transfer's address", async () => {
    const reversal = { reversalId: 'r-1', transferId: TRANSFER_ID } as Reversal;
    const result = decisions.rejectReversal(reversal);
    http
      .expectOne({
        method: 'POST',
        url: `/api/v1/transfers/${TRANSFER_ID}/reversals/r-1/rejection`,
      })
      .flush(
        { errorCode: 'REQUESTER_CANNOT_DECIDE_REVERSAL' },
        { status: 422, statusText: 'Refused' },
      );

    expect(await result).toEqual({
      done: false,
      message: 'The person who requested the reversal cannot decide it.',
    });
  });
});

describe('outcome messages', () => {
  it.each([
    ['POSTED', null, 'Approved and posted: the money has moved.'],
    ['FAILED', 'APPROVAL_EXPIRED', 'The transfer is FAILED (APPROVAL_EXPIRED).'],
    ['PENDING_APPROVAL', null, 'The transfer is now PENDING_APPROVAL.'],
  ])('describe a transfer answered as %s', (status, failureCode, message) => {
    expect(transferOutcome({ status, failureCode } as Transfer)).toBe(message);
  });

  it.each([
    [
      'POSTED',
      null,
      'Reversal approved and posted: the money has moved back and the transfer is REVERSED.',
    ],
    [
      'APPROVED',
      null,
      'Reversal approved. The posting outcome is not known yet; it is completed automatically.',
    ],
    ['REJECTED', 'INSUFFICIENT_FUNDS', 'The reversal is REJECTED (INSUFFICIENT_FUNDS).'],
  ])('describe a reversal answered as %s', (status, rejectionCode, message) => {
    expect(reversalOutcome({ status, rejectionCode } as Reversal)).toBe(message);
  });
});
