import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Transfer, TransferPage } from '../transfers/transfer';
import { ApprovalsPage } from './approvals-page';

const PENDING: Transfer = {
  transferId: '0b6b5f0e-0000-4000-8000-000000000001',
  status: 'PENDING_APPROVAL',
  approvalRequired: true,
  source: { accountId: 'a-1', iban: 'TR330009999000000000000001' },
  target: { accountId: 'a-2', iban: 'TR330009999000000000000002' },
  beneficiaryName: 'Mehmet Demir',
  amount: { amount: '250000.00', currency: 'TRY' },
  channel: 'MOBILE',
  makerUserId: 'maker-subject',
  checkerUserId: null,
  failureCode: null,
  requestedAt: '2026-12-08T09:30:00Z',
  approvedAt: null,
  postedAt: null,
  failedAt: null,
};

const QUEUE = (transfers: Transfer[]): TransferPage => ({
  transfers,
  page: 0,
  size: 20,
  totalTransfers: transfers.length,
});

describe('ApprovalsPage', () => {
  let fixture: ComponentFixture<ApprovalsPage>;
  let http: HttpTestingController;
  let page: HTMLElement;

  function expectQueueRead(): void {
    const request = http.expectOne((sent) => sent.url === '/api/v1/transfers');
    expect(request.request.params.get('status')).toBe('PENDING_APPROVAL');
    expect(request.request.params.get('reason')).toBe('TRANSACTION_REVIEW');
    request.flush(QUEUE([PENDING]));
  }

  function click(label: string): void {
    const button = [...page.querySelectorAll('button')].find(
      (candidate) => candidate.textContent?.trim() === label,
    );
    button?.click();
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ApprovalsPage);
    page = fixture.nativeElement as HTMLElement;
    TestBed.tick();
    expectQueueRead();
    await fixture.whenStable();
  });

  afterEach(() => http.verify());

  it('says that the view is recorded, and for which reason', () => {
    expect(page.textContent).toContain('Viewed for TRANSACTION_REVIEW; every page is recorded');
  });

  it('lists only the transfers that wait for approval, with the maker', () => {
    expect(page.querySelector('tbody tr')?.textContent).toContain('maker-subject');
    expect(page.querySelector('tbody tr')?.textContent).toContain('250,000.00 TRY');
  });

  it('approves after a confirmation, reports the posting and reads the queue again', async () => {
    click('Approve');
    await fixture.whenStable();
    expect(page.textContent).toContain('Approve and post 250,000.00 TRY?');
    click('Yes, approve');

    const approval = http.expectOne({
      method: 'POST',
      url: `/api/v1/transfers/${PENDING.transferId}/approval`,
    });
    expect(approval.request.headers.has('Idempotency-Key')).toBe(true);
    approval.flush({ ...PENDING, status: 'POSTED' });
    await vi.waitFor(() => expectQueueRead());
    await fixture.whenStable();

    expect(page.querySelector('[role=status]')?.textContent).toBe(
      'Approved and posted: the money has moved.',
    );
  });

  it('shows why a rejection was refused', async () => {
    click('Reject');
    await fixture.whenStable();
    click('Yes, reject');

    http
      .expectOne({ method: 'POST', url: `/api/v1/transfers/${PENDING.transferId}/rejection` })
      .flush({ errorCode: 'MAKER_CANNOT_REJECT' }, { status: 422, statusText: 'Refused' });
    await vi.waitFor(() => expectQueueRead());
    await fixture.whenStable();

    expect(page.querySelector('[role=alert]')?.textContent).toBe(
      'The person who requested the transfer cannot reject it.',
    );
  });
});
