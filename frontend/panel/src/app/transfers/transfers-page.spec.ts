import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { FakeKeycloak } from '../auth/testing/fake-keycloak';
import { chooseViewReason } from '../shared/testing/choose-view-reason';
import { Transfer, TransferPage, transferStatusFrom } from './transfer';
import { TransfersPage } from './transfers-page';

const FAILED_TRANSFER: Transfer = {
  transferId: '0b6b5f0e-0000-4000-8000-000000000001',
  status: 'FAILED',
  approvalRequired: true,
  source: { accountId: '6f1d2c4e-0000-4000-8000-000000000001', iban: 'TR330009999000000000000001' },
  target: { accountId: '6f1d2c4e-0000-4000-8000-000000000002', iban: 'TR330009999000000000000002' },
  beneficiaryName: 'Mehmet Demir',
  amount: { amount: '250000.00', currency: 'TRY' },
  channel: 'MOBILE',
  makerUserId: 'maker-subject',
  checkerUserId: 'checker-subject',
  failureCode: 'REJECTED_BY_CHECKER',
  requestedAt: '2026-12-08T09:30:00Z',
  approvedAt: null,
  postedAt: null,
  failedAt: '2026-12-08T09:40:00Z',
};

function page(transfers: Transfer[]): TransferPage {
  return { transfers, page: 0, size: 20, totalTransfers: transfers.length };
}

describe('TransfersPage', () => {
  let fixture: ComponentFixture<TransfersPage>;
  let http: HttpTestingController;

  async function open(status?: string, roles: string[] = ['TRANSFER_APPROVE']): Promise<void> {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        ...new FakeKeycloak(roles).providers(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TransfersPage);
    fixture.componentRef.setInput('status', status);
    await chooseViewReason(fixture, 'COMPLAINT');
  }

  function sentStatus(): string | null {
    const request = http.expectOne((sent) => sent.url === '/api/v1/transfers');
    request.flush(page([]));
    return request.request.params.get('status');
  }

  afterEach(() => http.verify());

  it('lists nothing before a reason is chosen, and sends it with the page', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        ...new FakeKeycloak(['TRANSFER_APPROVE']).providers(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TransfersPage);
    await fixture.whenStable();
    http.expectNone((sent) => sent.url === '/api/v1/transfers');

    await chooseViewReason(fixture, 'COMPLAINT');

    const request = http.expectOne((sent) => sent.url === '/api/v1/transfers');
    expect(request.request.params.get('reason')).toBe('COMPLAINT');
    request.flush(page([]));
  });

  it('lists every status unless one is chosen', async () => {
    await open();

    expect(sentStatus()).toBeNull();
  });

  it('asks only for the chosen status', async () => {
    await open('PENDING_APPROVAL');

    expect(sentStatus()).toBe('PENDING_APPROVAL');
  });

  it('ignores a status the service does not know, instead of sending it', async () => {
    await open('DELETED');

    expect(sentStatus()).toBeNull();
  });

  it('shows the transfer with its failure reason and both people', async () => {
    await open();
    http.expectOne((sent) => sent.url === '/api/v1/transfers').flush(page([FAILED_TRANSFER]));
    await fixture.whenStable();

    const row = (fixture.nativeElement as HTMLElement).querySelector('tbody tr')?.textContent ?? '';
    expect(row).toContain('TR330009999000000000000002');
    expect(row).toContain('250,000.00 TRY');
    expect(row).toContain('FAILED');
    expect(row).toContain('(REJECTED_BY_CHECKER)');
    expect(row).toContain('maker-subject');
    expect(row).toContain('checker-subject');
  });

  it('starts again on the first page when another status is chosen', async () => {
    await open();
    http.expectOne((sent) => sent.url === '/api/v1/transfers').flush(page([]));
    await fixture.whenStable();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const select = (fixture.nativeElement as HTMLElement).querySelector(
      'select',
    ) as HTMLSelectElement;

    select.value = 'POSTED';
    select.dispatchEvent(new Event('change'));

    expect(navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({
        queryParams: { status: 'POSTED', page: null },
        queryParamsHandling: 'merge',
      }),
    );
  });
});

describe('TransfersPage reversal requests', () => {
  const POSTED: Transfer = {
    ...FAILED_TRANSFER,
    transferId: '0b6b5f0e-0000-4000-8000-000000000002',
    status: 'POSTED',
    failureCode: null,
  };

  async function openAs(roles: string[]) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        ...new FakeKeycloak(roles).providers(),
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(TransfersPage);
    await chooseViewReason(fixture, 'CUSTOMER_REQUEST');
    http
      .expectOne((sent) => sent.url === '/api/v1/transfers')
      .flush(page([POSTED, FAILED_TRANSFER]));
    await fixture.whenStable();
    return { http, fixture, view: fixture.nativeElement as HTMLElement };
  }

  it('are offered to a reverser for posted transfers only', async () => {
    const { view, http } = await openAs(['TRANSFER_REVERSE']);

    const rows = [...view.querySelectorAll('tbody tr')];
    expect(rows[0].querySelector('button')?.textContent?.trim()).toBe('Reverse…');
    expect(rows[1].querySelector('button')).toBeNull();
    http.verify();
  });

  it('are not offered to a checker', async () => {
    const { view, http } = await openAs(['TRANSFER_APPROVE']);

    expect(view.querySelector('tbody button')).toBeNull();
    http.verify();
  });

  it('send the chosen reason code only after it was chosen', async () => {
    const { view, http, fixture } = await openAs(['TRANSFER_REVERSE']);
    const row = () => view.querySelector('tbody tr') as HTMLElement;
    const button = (label: string) =>
      [...row().querySelectorAll('button')].find(
        (candidate) => candidate.textContent?.trim() === label,
      ) as HTMLButtonElement;

    button('Reverse…').click();
    await fixture.whenStable();
    expect(button('Request reversal').disabled).toBe(true);
    const reason = row().querySelector('select') as HTMLSelectElement;
    reason.value = 'WRONG_BENEFICIARY';
    reason.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    button('Request reversal').click();

    const request = http.expectOne({
      method: 'POST',
      url: `/api/v1/transfers/${POSTED.transferId}/reversals`,
    });
    expect(request.request.body).toEqual({ reasonCode: 'WRONG_BENEFICIARY' });
    request.flush({ status: 'PENDING_APPROVAL' }, { status: 201, statusText: 'Created' });
    await vi.waitFor(() =>
      http.expectOne((sent) => sent.url === '/api/v1/transfers').flush(page([POSTED])),
    );
    await fixture.whenStable();

    expect(view.querySelector('[role=status]')?.textContent).toContain('Reversal requested');
    http.verify();
  });
});

describe('transferStatusFrom', () => {
  it('accepts only the listed statuses', () => {
    expect(transferStatusFrom('REVERSED')).toBe('REVERSED');
    expect(transferStatusFrom('posted')).toBeUndefined();
    expect(transferStatusFrom(undefined)).toBeUndefined();
  });
});
