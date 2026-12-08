import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { AuditPage } from './audit-page';
import { AuditRecord, AuditRecordPage, auditFilterFrom, formatMessage } from './audit-record';

const POSTED: AuditRecord = {
  sequenceNumber: 42,
  eventId: '5d0c8f1a-0000-4000-8000-000000000001',
  eventType: 'TransferPosted',
  schemaVersion: 1,
  topic: 'banking.transfer.posted.v1',
  occurredAt: '2026-12-08T09:30:00Z',
  correlationId: 'corr-123',
  actorUserId: 'checker-subject',
  recordedAt: '2026-12-08T09:30:01Z',
  hashFormat: 'v2',
  recordHash: 'a1b2c3d4e5f60718293a4b5c6d7e8f90',
  messageReadable: true,
  message: { beneficiaryName: 'M*** D***', targetIban: 'TR** **** **** **** **** ** 0002' },
};
const UNREADABLE: AuditRecord = {
  ...POSTED,
  sequenceNumber: 41,
  messageReadable: false,
  message: null,
};

const PAGE: AuditRecordPage = { records: [POSTED, UNREADABLE], page: 0, size: 20, totalRecords: 2 };

describe('AuditPage', () => {
  let fixture: ComponentFixture<AuditPage>;
  let http: HttpTestingController;
  let view: HTMLElement;

  async function open(inputs: Record<string, string> = {}) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AuditPage);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    TestBed.tick();
    const request = http.expectOne((sent) => sent.url === '/audit/records');
    request.flush(PAGE);
    await fixture.whenStable();
    view = fixture.nativeElement as HTMLElement;
    return request.request.params;
  }

  function button(label: string): HTMLButtonElement {
    return [...view.querySelectorAll('button')].find(
      (candidate) => candidate.textContent?.trim() === label,
    ) as HTMLButtonElement;
  }

  afterEach(() => http.verify());

  it('sends the filters from the address, and leaves out values the service would refuse', async () => {
    const params = await open({
      correlationId: 'corr-123',
      eventType: 'TransferPosted',
      page: '2',
    });

    expect(params.get('correlationId')).toBe('corr-123');
    expect(params.get('eventType')).toBe('TransferPosted');
    expect(params.get('page')).toBe('2');
    expect(auditFilterFrom('a b', 'transferposted')).toEqual({
      correlationId: undefined,
      eventType: undefined,
    });
  });

  it('shows the masked message as text on request, and says when one cannot be read', async () => {
    await open();
    expect(view.querySelector('pre')).toBeNull();
    expect(view.querySelectorAll('tbody tr')[1].textContent).toContain('Not readable');

    button('Show').click();
    await fixture.whenStable();

    expect(view.querySelector('pre')?.textContent).toBe(formatMessage(POSTED.message));
    expect(view.querySelector('pre')?.textContent).toContain('TR** **** **** **** **** ** 0002');
    button('Hide').click();
    await fixture.whenStable();
    expect(view.querySelector('pre')).toBeNull();
  });

  it('never turns a message into markup', () => {
    expect(formatMessage({ name: '<img src=x onerror=alert(1)>' })).toBe(
      '{\n  "name": "<img src=x onerror=alert(1)>"\n}',
    );
  });

  it('shows the start of each record hash, the whole one in the title', async () => {
    await open();

    const hash = view.querySelector('tbody td[title]') as HTMLElement;
    expect(hash.textContent?.trim()).toBe('a1b2c3d4e5f6…');
    expect(hash.title).toBe('v2:a1b2c3d4e5f60718293a4b5c6d7e8f90');
  });

  it('links each correlation id to its records', async () => {
    await open({ eventType: 'TransferPosted' });

    const link = view.querySelector('tbody a') as HTMLAnchorElement;
    expect(link.getAttribute('href')).toBe('/?correlationId=corr-123');
  });

  it('refuses a correlation id the service would reject, without navigating', async () => {
    await open();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');
    (view.querySelector('input') as HTMLInputElement).value = 'not valid!';

    view.querySelector('form')?.dispatchEvent(new Event('submit'));
    await fixture.whenStable();

    expect(navigate).not.toHaveBeenCalled();
    expect(view.querySelector('form [role=alert]')?.textContent).toContain('1 to 64 letters');
  });

  it('filters by the typed correlation id and the chosen type, from the first page', async () => {
    await open();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    (view.querySelector('input') as HTMLInputElement).value = ' corr-9 ';
    (view.querySelector('select') as HTMLSelectElement).value = 'TransferFailed';

    view.querySelector('form')?.dispatchEvent(new Event('submit'));

    expect(navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({
        queryParams: { correlationId: 'corr-9', eventType: 'TransferFailed', page: null },
      }),
    );
  });

  it('verifies the chain only on request and reports a break', async () => {
    await open();
    http.expectNone('/audit/verify');

    button('Verify the chain').click();
    http.expectOne('/audit/verify').flush({
      status: 'BROKEN',
      verifiedRecords: 40,
      firstBrokenSequenceNumber: 41,
      breakReason: 'RECORD_HASH_MISMATCH',
    });
    await vi.waitFor(() => expect(view.querySelector('.chain [role=alert]')).not.toBeNull());

    expect(view.querySelector('.chain [role=alert]')?.textContent).toContain(
      'BROKEN at record 41 (RECORD_HASH_MISMATCH); records that hold before it: 40.',
    );
  });

  it('reports a valid chain', async () => {
    await open();

    button('Verify the chain').click();
    http.expectOne('/audit/verify').flush({
      status: 'VALID',
      verifiedRecords: 42,
      firstBrokenSequenceNumber: null,
      breakReason: null,
    });
    await vi.waitFor(() => expect(view.querySelector('.chain [role=status]')).not.toBeNull());

    expect(view.querySelector('.chain [role=status]')?.textContent).toContain(
      'VALID; records checked: 42.',
    );
  });
});
