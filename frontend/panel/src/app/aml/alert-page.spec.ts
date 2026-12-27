import { Alert } from './alert';
import { AlertPage } from './alert-page';
import { PageTest } from '../testing/page-test';
import {
  alert,
  ALERT_ID,
  alertSummary,
  amlCase,
  CASE_ID,
  MASKED,
  NOTE,
  TRANSFER_ID,
} from './testing/aml-samples';

const URL = `/api/v1/aml/alerts/${ALERT_ID}`;
const IN_CASE = alert({ summary: alertSummary({ status: 'IN_CASE', caseId: CASE_ID }) });

async function open(roles: string[], shown: Alert): Promise<PageTest<AlertPage>> {
  const page = new PageTest(AlertPage, roles, { alertId: ALERT_ID });
  await page.answer(URL, shown);
  return page;
}

describe('AlertPage', () => {
  it('shows what was detected, with the parties masked and no way to open them outside a case', async () => {
    const page = await open(['AML_ANALYST'], alert());

    expect(page.text).toContain('R01, version 1');
    expect(page.text).toContain('28,500.00 TRY');
    expect(page.text).toContain('A*** S***');
    expect(page.buttons()).toEqual(['Open a case', 'Dismiss…']);
    page.http.verify();
  });

  it('asks for a reason when none came along, and takes it to the next alert', async () => {
    const page = new PageTest(AlertPage, ['AML_ANALYST'], { alertId: ALERT_ID });
    await page.fail(URL, 400, 'VIEW_REASON_REQUIRED');
    expect(page.buttons()).toEqual(['Show the alert…']);

    await page.lookFor('CASEWORK');
    const request = await page.answer(URL, alert());
    expect(request.request.params.get('reason')).toBe('CASEWORK');

    page.show({ alertId: 'next' });
    const next = page.http.expectOne((sent) => sent.url === '/api/v1/aml/alerts/next');
    expect(next.request.params.get('reason')).toBe('CASEWORK');
  });

  it('dismisses with a reason and a note, and only when both are there', async () => {
    const page = await open(['AML_ANALYST'], alert());
    await page.click('Dismiss…');
    await page.type('too short');
    await page.choose('EXPECTED_ACTIVITY');
    expect(page.element.querySelector<HTMLButtonElement>('form [type=submit]')?.disabled).toBe(
      true,
    );

    await page.type(NOTE);
    await page.click('Dismiss');
    const sent = page.posted(`${URL}/dismissal`);
    expect(sent.request.body).toEqual({ reasonCode: 'EXPECTED_ACTIVITY', note: NOTE });
    sent.flush({});
    await page.answer(URL, alert({ summary: alertSummary({ status: 'DISMISSED' }) }));

    expect(page.text).toContain('Alert dismissed.');
    expect(page.buttons()).toEqual([]);
  });

  it('keeps the note when the service refuses it', async () => {
    const page = await open(['AML_ANALYST'], alert());
    await page.click('Dismiss…');
    await page.choose('DATA_ERROR');
    await page.type(NOTE);
    await page.click('Dismiss');
    page
      .posted(`${URL}/dismissal`)
      .flush(
        { errorCode: 'NOTE_NAMES_PERSONAL_NUMBER' },
        { status: 422, statusText: 'Unprocessable' },
      );
    await page.answer(URL, alert());

    expect(page.text).toContain('The note contains an IBAN or a TCKN.');
    expect(page.element.querySelector('textarea')?.value).toBe(NOTE);
    expect(page.element.querySelector('textarea')?.getAttribute('spellcheck')).toBe('false');
  });

  it('never offers to dismiss a sanctions alert, and proposes it for the whitelist', async () => {
    const page = await open(
      ['AML_ANALYST'],
      alert({
        sanctionsMatch: {
          listSource: 'OFAC_SDN',
          listEntryId: 'SDN-1001',
          listVersionId: 'v',
          similarity: '0.9100',
        },
      }),
    );
    expect(page.buttons()).toEqual(['Open a case', 'Propose for the whitelist…']);

    await page.click('Propose for the whitelist…');
    await page.choose('DIFFERENT_BIRTH_DATE');
    await page.type(NOTE);
    await page.set<HTMLInputElement>('form input', '90', 'input');
    await page.click('Propose for the whitelist');
    const sent = page.posted('/api/v1/aml/sanctions-whitelist');

    expect(sent.request.body).toEqual({
      alertId: ALERT_ID,
      reasonCode: 'DIFFERENT_BIRTH_DATE',
      note: NOTE,
      validityDays: 90,
    });
  });

  it('opens a case and goes to it', async () => {
    const page = await open(['AML_ANALYST'], alert());
    const navigate = vi.spyOn(page.router, 'navigate').mockResolvedValue(true);

    await page.click('Open a case');
    await page.click('Yes, open a case');
    const sent = page.posted('/api/v1/aml/cases');
    expect(sent.request.body).toEqual({ alertId: ALERT_ID });
    sent.flush(amlCase());

    await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith(['/aml-cases', CASE_ID]));
  });

  it('opens parties for a reason, and forgets them with the next alert', async () => {
    const page = await open(['AML_SUPERVISOR'], IN_CASE);
    await page.click('Open…');
    await page.choose('DECISION_REVIEW');
    await page.click('Open');
    const sent = page.posted(`/api/v1/aml/cases/${CASE_ID}/party-reveals`);
    expect(sent.request.body).toEqual({ transferId: TRANSFER_ID, reasonCode: 'DECISION_REVIEW' });
    sent.flush({ ...MASKED, beneficiaryName: 'Ayşe Sentetik' });
    await vi.waitFor(() => expect(page.text).toContain('Ayşe Sentetik'));
    expect(page.text).toContain('Opened and recorded');

    page.show({ alertId: 'another' });
    await page.answer('/api/v1/aml/alerts/another', IN_CASE);
    expect(page.text).not.toContain('Ayşe Sentetik');
  });

  it('says that erased parties are gone for good', async () => {
    const erased = {
      ...MASKED,
      state: 'ERASED' as const,
      sourceIban: null,
      targetIban: null,
      beneficiaryName: null,
    };
    const page = await open(['AML_SUPERVISOR'], { ...IN_CASE, parties: [erased] });

    expect(page.text).toContain('The retention period for personal data has ended');
    expect(page.buttons()).toEqual([]);
  });

  it('opens the note of a dismissal for a reason, and offers no second dismissal', async () => {
    const page = await open(
      ['AML_ANALYST'],
      alert({
        dismissal: {
          alertId: ALERT_ID,
          reasonCode: 'DATA_ERROR',
          dismissedBy: 'own-subject',
          dismissedAt: '2026-12-22T10:00:00Z',
          verdict: 'OVERTURNED',
          reviewedBy: 'supervisor-subject',
          reviewedAt: '2026-12-22T12:00:00Z',
        },
      }),
    );
    expect(page.text).toContain('OVERTURNED by supervisor-subject');
    expect(page.buttons()).toEqual(['Open a case', 'Open the note…']);

    await page.click('Open the note…');
    await page.choose('INVESTIGATION');
    await page.click('Open the note');
    page.posted(`${URL}/dismissal-note-reveals`).flush({ alertId: ALERT_ID, note: NOTE });

    await vi.waitFor(() => expect(page.text).toContain(NOTE));
  });

  it('says when there is no such alert', async () => {
    const page = new PageTest(AlertPage, ['AML_ANALYST'], { alertId: ALERT_ID });
    await page.fail(URL, 404);

    expect(page.text).toContain('Nothing was found at this address.');
  });
});
