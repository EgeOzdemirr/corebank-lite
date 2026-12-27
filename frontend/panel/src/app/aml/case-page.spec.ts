import { TestBed } from '@angular/core/testing';
import { AlertSummary } from './alert';
import { AmlCase } from './aml-case';
import { CasePage } from './case-page';
import { PageTest } from '../testing/page-test';
import {
  alert,
  ALERT_ID,
  alertSummary,
  amlCase,
  CASE_ID,
  caseFile,
  NOTE,
  pageOf,
  pendingCase,
} from './testing/aml-samples';

const URL = `/api/v1/aml/cases/${CASE_ID}`;

async function open(
  roles: string[],
  shown: AmlCase,
  ...undecided: AlertSummary[]
): Promise<PageTest<CasePage>> {
  const page = new PageTest(CasePage, roles, { caseId: CASE_ID });
  await answer(page, shown, ...undecided);
  return page;
}

async function answer(
  page: PageTest<CasePage>,
  shown: AmlCase,
  ...undecided: AlertSummary[]
): Promise<void> {
  await page.answerFirst(URL, caseFile(shown));
  await page.answer(`${URL}/undecided-alerts`, pageOf(...undecided));
}

function approveButton(page: PageTest<CasePage>): HTMLButtonElement | undefined {
  return [...page.element.querySelectorAll('button')].find(
    (button) => button.textContent?.trim() === 'Approve closure',
  );
}

async function shows(page: PageTest<CasePage>, text: string): Promise<void> {
  await vi.waitFor(() => {
    TestBed.tick();
    expect(page.text).toContain(text);
  });
}

describe('CasePage', () => {
  it('lets a supervisor approve the version they see, when nothing is undecided', async () => {
    const page = await open(['AML_SUPERVISOR'], pendingCase());
    expect(page.buttons()).toEqual(['Approve closure', 'Send back…', 'Open the notes…']);

    await page.click('Approve closure');
    await page.click('Yes, approve closure');
    const sent = page.posted(`${URL}/closure-approval`);
    expect(sent.request.body).toEqual({ version: 3 });
    sent.flush(pendingCase());
    await answer(page, { ...pendingCase(), status: 'CLOSED' });

    expect(page.text).toContain('Case closed.');
    expect(page.text).not.toContain('Undecided alerts of this customer');
  });

  it('lists undecided alerts, and does not offer an approval over them', async () => {
    const page = await open(['AML_SUPERVISOR'], pendingCase(), alertSummary());

    expect(page.text).toContain('1 undecided. The closure cannot be approved');
    expect(page.element.querySelector(`a[href="/aml-alerts/${ALERT_ID}"]`)).not.toBeNull();
    expect(approveButton(page)?.disabled).toBe(true);
    expect(page.buttons()).not.toContain('Add to this case');
  });

  it('does not offer an approval while the undecided alerts are not known', async () => {
    const page = new PageTest(CasePage, ['AML_SUPERVISOR'], { caseId: CASE_ID });
    await page.answerFirst(URL, caseFile(pendingCase()));
    await vi.waitFor(() => {
      TestBed.tick();
      expect(approveButton(page)?.disabled).toBe(true);
    });

    await page.fail(`${URL}/undecided-alerts`, 503);
    expect(approveButton(page)?.disabled).toBe(true);
  });

  it('shows an alert that arrived just before the approval', async () => {
    const page = await open(['AML_SUPERVISOR'], pendingCase());
    await page.click('Approve closure');
    await page.click('Yes, approve closure');
    page
      .posted(`${URL}/closure-approval`)
      .flush(
        { errorCode: 'CUSTOMER_HAS_UNDECIDED_ALERTS', undecidedAlertIds: [ALERT_ID] },
        { status: 409, statusText: 'Conflict' },
      );
    await answer(page, pendingCase(), alertSummary());

    expect(page.text).toContain('The customer has alerts nobody has decided on');
    expect(page.text).toContain('1 undecided.');
  });

  it('sends a case back with a reason and a note', async () => {
    const page = await open(['AML_SUPERVISOR'], pendingCase());
    await page.click('Send back…');
    await page.choose('MORE_ALERTS_TO_EXAMINE');
    await page.type(NOTE);
    await page.click('Send back');

    expect(page.posted(`${URL}/closure-return`).request.body).toEqual({
      version: 3,
      reasonCode: 'MORE_ALERTS_TO_EXAMINE',
      note: NOTE,
    });
  });

  it('lets the assigned analyst add alerts and propose a closure; the reason names the outcome', async () => {
    const page = await open(['AML_ANALYST'], amlCase(), alertSummary());
    expect(page.buttons()).toEqual([
      'Add to this case',
      'Add a note…',
      'Propose closure…',
      'Open the notes…',
    ]);

    await page.click('Add to this case');
    const added = page.posted(`${URL}/alerts`);
    expect(added.request.body).toEqual({ alertId: ALERT_ID });
    added.flush(amlCase());
    await answer(page, amlCase());
    expect(page.text).toContain('None.');

    await page.click('Propose closure…');
    await page.choose('UNEXPLAINED_ACTIVITY');
    await page.type(NOTE);
    await page.click('Propose closure');
    expect(page.posted(`${URL}/closure-proposal`).request.body).toEqual({
      outcome: 'STR_DRAFTED',
      reasonCode: 'UNEXPLAINED_ACTIVITY',
      note: NOTE,
    });
  });

  it('offers a colleague to take the case over, and nothing that needs the assignment', async () => {
    const page = await open(['AML_ANALYST'], amlCase({ assignedTo: 'analyst-subject' }));
    expect(page.buttons()).toEqual(['Take the case', 'Add a note…']);

    await page.click('Take the case');
    expect(page.text).toContain('Take the case over from a colleague?');
    await page.click('Yes, take the case');
    page.posted(`${URL}/assignment`).flush(amlCase());
    await answer(page, amlCase());
    expect(page.text).toContain('The case is yours.');

    await page.click('Add a note…');
    await page.type(NOTE);
    await page.click('Add a note');
    expect(page.posted(`${URL}/notes`).request.body).toEqual({ note: NOTE });
  });

  it('shows notes under their steps once they are opened, and forgets them with the next case', async () => {
    const page = await open(['AML_SUPERVISOR'], pendingCase());
    expect(page.text).not.toContain(NOTE);
    await page.click('Open the notes…');
    await page.choose('DECISION_REVIEW');
    await page.click('Open the notes');
    page.posted(`${URL}/note-reveals`).flush({ caseId: CASE_ID, notes: [{ step: 2, note: NOTE }] });
    await vi.waitFor(() => expect(page.text).toContain(NOTE));
    expect(page.buttons()).not.toContain('Open the notes…');

    page.show({ caseId: 'another' });
    await page.answerFirst('/api/v1/aml/cases/another', caseFile(pendingCase()));
    await page.answer('/api/v1/aml/cases/another/undecided-alerts', pageOf());
    expect(page.text).not.toContain(NOTE);
  });

  it('shows the report draft on request, marked as simulated', async () => {
    const page = await open(['AML_SUPERVISOR'], pendingCase('STR_DRAFTED'));
    await page.click('Show the draft', false);
    await page.answer(`${URL}/report-draft`, {
      notice: 'SIMULATED DRAFT - sent to no authority',
      status: 'AWAITING_APPROVAL',
      reasonCode: 'UNEXPLAINED_ACTIVITY',
      activityFrom: '2026-12-22T01:00:00Z',
      activityUntil: '2026-12-22T09:00:00Z',
      draftedBy: 'analyst-subject',
      draftedAt: '2026-12-22T11:00:00Z',
      approvedBy: null,
      approvedAt: null,
      alerts: [alert()],
    });

    expect(page.text).toContain('SIMULATED DRAFT - sent to no authority');
    expect(page.text).toContain('A*** S***');
  });

  it('downloads the evidence of a closed case, and says why it cannot', async () => {
    const save = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    // jsdom has neither.
    const createObjectURL = vi.fn(() => 'blob:evidence');
    Object.assign(globalThis.URL, { createObjectURL, revokeObjectURL: vi.fn() });
    const page = await open(['AML_SUPERVISOR'], { ...pendingCase(), status: 'CLOSED' });
    const pack = new Blob(['pack']);

    await page.click('Download the evidence pack', false);
    await page.answer(`${URL}/evidence-pack`, pack);
    await shows(page, `case-${CASE_ID}.zip downloaded.`);
    expect(createObjectURL).toHaveBeenCalledWith(pack);
    expect(save).toHaveBeenCalledOnce();

    await page.click('Download the evidence pack', false);
    page.http
      .expectOne(`${URL}/evidence-pack`)
      .flush(new Blob(['{"errorCode":"EVIDENCE_PACK_NOT_FOUND"}']), {
        status: 404,
        statusText: 'Not Found',
      });
    await shows(page, 'The case has no evidence pack');

    await page.click('Download the evidence pack', false);
    page.http
      .expectOne(`${URL}/evidence-pack`)
      .flush(new Blob(['no JSON']), { status: 502, statusText: 'Bad Gateway' });
    await shows(page, 'No answer from the service (HTTP 502)');
    expect(save).toHaveBeenCalledOnce();
  });

  it("shows an analyst's own case without a question, and asks about any other", async () => {
    const page = await open(['AML_ANALYST'], amlCase());
    expect(page.element.querySelector('panel-view-reason')).toBeNull();

    page.show({ caseId: 'another' });
    await page.fail('/api/v1/aml/cases/another', 400, 'VIEW_REASON_REQUIRED');
    expect(page.buttons()).toEqual(['Show the case…']);
    page.http.expectNone((sent) => sent.url.endsWith('/undecided-alerts'));

    await page.lookFor('DECISION_REVIEW');
    for (const path of ['', '/undecided-alerts']) {
      const request = await page.answerFirst(
        `/api/v1/aml/cases/another${path}`,
        path === '' ? caseFile(pendingCase()) : pageOf(),
      );
      expect(request.request.params.get('reason')).toBe('DECISION_REVIEW');
    }
  });

  it('downloads the evidence for the reason the case was opened with', async () => {
    const page = new PageTest(CasePage, ['AML_SUPERVISOR'], { caseId: CASE_ID });
    await page.fail(URL, 400, 'VIEW_REASON_REQUIRED');
    await page.lookFor('INVESTIGATION');
    await answer(page, { ...pendingCase(), status: 'CLOSED' });

    await page.click('Download the evidence pack', false);
    const request = await vi.waitFor(() =>
      page.http.expectOne((sent) => sent.url === `${URL}/evidence-pack`),
    );
    expect(request.request.params.get('reason')).toBe('INVESTIGATION');
  });

  it('offers no evidence before the closure', async () => {
    const page = await open(['AML_SUPERVISOR'], pendingCase());

    expect(page.buttons()).not.toContain('Download the evidence pack');
  });

  it('says that a case without a known customer takes alerts on one account only', async () => {
    const page = await open(['AML_ANALYST'], amlCase({ customerId: null }));

    expect(page.text).toContain('not known yet; the case takes alerts on account');
  });
});
