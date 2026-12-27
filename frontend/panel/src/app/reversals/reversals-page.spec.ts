import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { FakeKeycloak } from '../auth/testing/fake-keycloak';
import { chooseViewReason } from '../shared/testing/choose-view-reason';
import { Reversal, ReversalPage } from './reversal';
import { ReversalsPage } from './reversals-page';

function reversal(
  reversalId: string,
  status: string,
  rejectionCode: string | null = null,
): Reversal {
  return {
    reversalId,
    transferId: '0b6b5f0e-0000-4000-8000-000000000001',
    status,
    reasonCode: 'DUPLICATE_TRANSFER',
    amount: { amount: '1500.00', currency: 'TRY' },
    requesterUserId: 'reverser-subject',
    checkerUserId: null,
    rejectionCode,
    requestedAt: '2026-12-08T09:30:00Z',
    approvedAt: null,
    postedAt: null,
    rejectedAt: null,
  };
}

const LIST: ReversalPage = {
  reversals: [
    reversal('r-pending', 'PENDING_APPROVAL'),
    reversal('r-rejected', 'REJECTED', 'INSUFFICIENT_FUNDS'),
  ],
  page: 0,
  size: 20,
  totalReversals: 2,
};

async function open(roles: string[], status?: string) {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      ...new FakeKeycloak(roles).providers(),
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const fixture = TestBed.createComponent(ReversalsPage);
  fixture.componentRef.setInput('status', status);
  await fixture.whenStable();
  http.expectNone((sent) => sent.url === '/api/v1/reversals');
  await chooseViewReason(fixture, 'TRANSACTION_REVIEW');
  const request = http.expectOne((sent) => sent.url === '/api/v1/reversals');
  request.flush(LIST);
  await fixture.whenStable();
  return { http, fixture, request, page: fixture.nativeElement as HTMLElement };
}

describe('ReversalsPage', () => {
  it('asks for the chosen status only', async () => {
    const { request, http } = await open(['TRANSFER_REVERSE'], 'PENDING_APPROVAL');

    expect(request.request.params.get('status')).toBe('PENDING_APPROVAL');
    expect(request.request.params.get('reason')).toBe('TRANSACTION_REVIEW');
    http.verify();
  });

  it('lets a checker decide pending reversals only, and shows why others were rejected', async () => {
    const { page, http } = await open(['TRANSFER_APPROVE']);

    const rows = [...page.querySelectorAll('tbody tr')];
    expect(rows[0].querySelectorAll('button')).toHaveLength(2);
    expect(rows[1].querySelectorAll('button')).toHaveLength(0);
    expect(rows[1].textContent).toContain('(INSUFFICIENT_FUNDS)');
    http.verify();
  });

  it('shows a reverser the queue without any decision', async () => {
    const { page, http } = await open(['TRANSFER_REVERSE']);

    expect(page.querySelectorAll('tbody button')).toHaveLength(0);
    expect(page.textContent).not.toContain('Decision');
    http.verify();
  });

  it('approves a reversal at its address and reads the queue again', async () => {
    const { page, http, fixture } = await open(['TRANSFER_APPROVE']);
    const click = (label: string) =>
      [...page.querySelectorAll('button')]
        .find((button) => button.textContent?.trim() === label)
        ?.click();

    click('Approve');
    await fixture.whenStable();
    click('Yes, approve');
    http
      .expectOne({
        method: 'POST',
        url: '/api/v1/transfers/0b6b5f0e-0000-4000-8000-000000000001/reversals/r-pending/approval',
      })
      .flush({ ...reversal('r-pending', 'POSTED') });
    await vi.waitFor(() => http.expectOne((sent) => sent.url === '/api/v1/reversals').flush(LIST));
    await fixture.whenStable();

    expect(page.querySelector('[role=status]')?.textContent).toContain('the transfer is REVERSED');
    http.verify();
  });
});
