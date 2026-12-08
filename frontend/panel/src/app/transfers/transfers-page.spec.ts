import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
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

  function open(status?: string): void {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TransfersPage);
    fixture.componentRef.setInput('status', status);
    TestBed.tick();
  }

  function sentStatus(): string | null {
    const request = http.expectOne((sent) => sent.url === '/api/v1/transfers');
    request.flush(page([]));
    return request.request.params.get('status');
  }

  afterEach(() => http.verify());

  it('lists every status unless one is chosen', () => {
    open();

    expect(sentStatus()).toBeNull();
  });

  it('asks only for the chosen status', () => {
    open('PENDING_APPROVAL');

    expect(sentStatus()).toBe('PENDING_APPROVAL');
  });

  it('ignores a status the service does not know, instead of sending it', () => {
    open('DELETED');

    expect(sentStatus()).toBeNull();
  });

  it('shows the transfer with its failure reason and both people', async () => {
    open();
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
    open();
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

describe('transferStatusFrom', () => {
  it('accepts only the listed statuses', () => {
    expect(transferStatusFrom('REVERSED')).toBe('REVERSED');
    expect(transferStatusFrom('posted')).toBeUndefined();
    expect(transferStatusFrom(undefined)).toBeUndefined();
  });
});
