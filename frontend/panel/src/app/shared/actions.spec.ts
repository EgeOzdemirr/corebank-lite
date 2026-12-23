import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { describeActionError } from './action-error';
import { ConfirmButton } from './confirm-button';
import { IdempotencyKeys } from './idempotency-keys';

function refusal(status: number, errorCode?: string): HttpErrorResponse {
  return new HttpErrorResponse({
    status,
    error: errorCode === undefined ? null : { errorCode, detail: 'internal text' },
  });
}

describe('describeActionError', () => {
  it('explains a known refusal in words, never with the response text', () => {
    const failure = describeActionError(refusal(422, 'MAKER_CANNOT_APPROVE'));

    expect(failure).toEqual({
      message: 'The person who requested the transfer cannot approve it.',
      outcomeUnknown: false,
    });
  });

  it('names an unknown code without trusting its content', () => {
    expect(describeActionError(refusal(409, 'SOMETHING_NEW')).message).toBe(
      'The action was refused (HTTP 409, SOMETHING_NEW).',
    );
    expect(describeActionError(refusal(400, '<b>x</b>')).message).toBe(
      'The action was refused (HTTP 400).',
    );
  });

  it('does not call an unknown outcome a refusal', () => {
    expect(describeActionError(refusal(502)).message).toBe(
      'No answer from the service (HTTP 502); the outcome is unknown. Try again: it will not be done twice.',
    );
  });

  it('advises what the caller says when a second try could act twice', () => {
    expect(describeActionError(refusal(0), 'Reload the page.').message).toBe(
      'The gateway could not be reached; the outcome is unknown. Reload the page.',
    );
  });

  it.each([
    [refusal(0), true],
    [refusal(502), true],
    [refusal(503, 'ACCOUNT_SERVICE_UNAVAILABLE'), true],
    [refusal(409, 'IDEMPOTENCY_REQUEST_IN_PROGRESS'), true],
    [refusal(409, 'INVALID_STATE_TRANSITION'), false],
    [refusal(403), false],
  ])('knows whether the outcome of %s is unknown', (error, unknown) => {
    expect(describeActionError(error).outcomeUnknown).toBe(unknown);
  });

  it('says nothing was sent when the panel itself failed', () => {
    expect(describeActionError(new Error('boom'))).toEqual({
      message: 'The action failed in the panel; nothing was sent.',
      outcomeUnknown: false,
    });
  });
});

describe('IdempotencyKeys', () => {
  it('keeps one key per action until it is settled', () => {
    const keys = TestBed.inject(IdempotencyKeys);
    const first = keys.keyFor('approve-transfer:1');

    expect(keys.keyFor('approve-transfer:1')).toBe(first);
    expect(keys.keyFor('approve-transfer:2')).not.toBe(first);
    expect(first).toMatch(/^[A-Za-z0-9_-]{1,64}$/);

    keys.settle('approve-transfer:1');
    expect(keys.keyFor('approve-transfer:1')).not.toBe(first);
  });
});

describe('ConfirmButton', () => {
  it('acts only after the second click, and can be cancelled', async () => {
    const fixture = TestBed.createComponent(ConfirmButton);
    fixture.componentRef.setInput('label', 'Approve');
    fixture.componentRef.setInput('question', 'Approve and post 1,500.00 TRY?');
    const confirmed = vi.fn();
    fixture.componentInstance.confirmed.subscribe(confirmed);
    const element = fixture.nativeElement as HTMLElement;
    const buttons = () => [...element.querySelectorAll('button')];
    await fixture.whenStable();

    buttons()[0].click();
    await fixture.whenStable();
    expect(element.textContent).toContain('Approve and post 1,500.00 TRY?');
    expect(confirmed).not.toHaveBeenCalled();
    buttons()[1].click();
    await fixture.whenStable();
    expect(buttons().map((button) => button.textContent?.trim())).toEqual(['Approve']);

    buttons()[0].click();
    await fixture.whenStable();
    buttons()[0].click();
    expect(confirmed).toHaveBeenCalledTimes(1);
  });
});
