import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { AuditPage } from './audit-page';
import {
  AuditRecord,
  AuditRecordPage,
  auditFilterFrom,
  describeAuditLoadError,
  formatMessage,
} from './audit-record';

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

const PAGE: AuditRecordPage = {
  records: [POSTED, UNREADABLE],
  page: 0,
  size: 20,
  totalRecords: 42,
  upTo: 42,
  unindexedRecords: null,
};
const CASE_ID = '5d0c8f1a-0000-4000-8000-0000000000ca';

describe('AuditPage', () => {
  let fixture: ComponentFixture<AuditPage>;
  let http: HttpTestingController;
  let view: HTMLElement;

  async function visit(inputs: Record<string, string> = {}) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AuditPage);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    await fixture.whenStable();
    view = fixture.nativeElement as HTMLElement;
  }

  /** Answers the one read under way and says what it asked for. */
  async function answerRead(page: AuditRecordPage = PAGE) {
    TestBed.tick();
    const read = http.expectOne((sent) => sent.url === '/audit/records');
    read.flush(page);
    await fixture.whenStable();
    return read.request.params;
  }

  async function open(
    inputs: Record<string, string> = {},
    reason = 'AUDIT_SAMPLING',
    page: AuditRecordPage = PAGE,
  ) {
    await visit(inputs);
    button('List the records…').click();
    await fixture.whenStable();
    const select = view.querySelector('panel-reason-form select') as HTMLSelectElement;
    select.value = reason;
    select.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    view
      .querySelector('panel-reason-form form')
      ?.dispatchEvent(new Event('submit', { cancelable: true }));
    return answerRead(page);
  }

  async function submitFilter() {
    view.querySelector('form')?.dispatchEvent(new Event('submit'));
    await fixture.whenStable();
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
    expect(auditFilterFrom({ correlationId: 'a b', eventType: 'transferposted' })).toEqual({
      correlationId: undefined,
      eventType: undefined,
    });
  });

  it('lists nothing before a reason is chosen, and sends the reason with every page', async () => {
    await visit();
    TestBed.tick();
    http.expectNone((sent) => sent.url === '/audit/records');
    expect(view.querySelector('table')).toBeNull();

    TestBed.resetTestingModule();
    const params = await open({}, 'INVESTIGATION');

    expect(params.get('reason')).toBe('INVESTIGATION');
    expect(view.textContent).toContain('Read for INVESTIGATION');
  });

  it('cuts the next pages from the list the first page began, and a new filter begins another', async () => {
    const first = await open();
    fixture.componentRef.setInput('page', '1');
    const second = await answerRead({ ...PAGE, page: 1 });
    fixture.componentRef.setInput('eventType', 'AuditRecordsRead');
    const filtered = await answerRead({ ...PAGE, page: 1 });
    fixture.componentRef.setInput('page', undefined);
    const newest = await answerRead({ ...PAGE, upTo: 45 });
    fixture.componentRef.setInput('page', '1');
    const afterNewest = await answerRead({ ...PAGE, page: 1, upTo: 45 });

    expect(first.has('upTo')).toBe(false);
    expect(second.get('upTo')).toBe('42');
    expect(filtered.has('upTo')).toBe(false);
    expect(newest.has('upTo')).toBe(false);
    expect(afterNewest.get('upTo')).toBe('45');
    expect(afterNewest.get('reason')).toBe('AUDIT_SAMPLING');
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
        queryParams: {
          correlationId: 'corr-9',
          eventType: 'TransferFailed',
          subjectType: null,
          subjectId: null,
          page: null,
        },
      }),
    );
  });

  it('searches for what the records are about, and says what the search may have missed', async () => {
    const params = await open({ subjectType: 'CASE', subjectId: CASE_ID }, 'INVESTIGATION', {
      ...PAGE,
      unindexedRecords: 3,
    });

    expect(params.get('subjectType')).toBe('CASE');
    expect(params.get('subjectId')).toBe(CASE_ID);
    expect(view.querySelector('p[role=status]')?.textContent).toContain('3 records');
  });

  it('puts a subject into the address only as a whole', async () => {
    await open();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const type = view.querySelector('[name=subjectType]') as HTMLSelectElement;
    const id = view.querySelector('[name=subjectId]') as HTMLInputElement;

    type.value = 'CASE';
    await submitFilter();
    expect(view.querySelector('form [role=alert]')?.textContent).toContain('full id');
    id.value = 'Ayşe Sentetik';
    await submitFilter();
    expect(navigate).not.toHaveBeenCalled();
    id.value = ` ${CASE_ID} `;
    await submitFilter();

    expect(view.querySelector('form [role=alert]')).toBeNull();
    expect(navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({
        queryParams: expect.objectContaining({ subjectType: 'CASE', subjectId: CASE_ID }),
      }),
    );
  });

  it('says that the index is being built, and not that nothing was found', () => {
    const answer = (error: unknown) => new HttpErrorResponse({ status: 503, error });

    expect(describeAuditLoadError(answer({ errorCode: 'SUBJECT_INDEX_NOT_BUILT' }))).toContain(
      'being built',
    );
    expect(describeAuditLoadError(answer(null))).toContain('HTTP 503');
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
