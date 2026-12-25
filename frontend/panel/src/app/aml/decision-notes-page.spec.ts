import { PageTest } from '../testing/page-test';
import { DecisionNotesPage } from './decision-notes-page';
import { ALERT_ID, CASE_ID, NOTE } from './testing/aml-samples';

const AUDITOR = ['AUDIT_READ'];
const CASE_NOTES = `/api/v1/aml/cases/${CASE_ID}/note-reveals`;
const ALERT_NOTE = `/api/v1/aml/alerts/${ALERT_ID}/dismissal-note-reveals`;
const OPEN = 'Open for AUDIT_SAMPLING';

describe('DecisionNotesPage', () => {
  it('opens a case only on request, for the one reason an auditor has', async () => {
    const page = new PageTest(DecisionNotesPage, AUDITOR, { case: CASE_ID });
    page.http.expectNone(CASE_NOTES);

    await page.click(OPEN);
    const sent = page.posted(CASE_NOTES);
    expect(sent.request.body).toEqual({ reasonCode: 'AUDIT_SAMPLING' });
    sent.flush({ caseId: CASE_ID, notes: [{ step: 3, note: NOTE }] });

    await vi.waitFor(() => expect(page.text).toContain(NOTE));
    expect(page.text).toContain('Step 3');
    expect(page.text).toContain('the opening is on record');
    expect(localStorage.length + sessionStorage.length).toBe(0);
  });

  it('opens the note of a dismissal, and forgets it with the next decision', async () => {
    const page = new PageTest(DecisionNotesPage, AUDITOR, { alert: ALERT_ID });
    await page.click(OPEN);
    page.posted(ALERT_NOTE).flush({ alertId: ALERT_ID, note: NOTE });
    await vi.waitFor(() => expect(page.text).toContain(NOTE));

    page.show({ alert: CASE_ID });
    await page.fixture.whenStable();

    expect(page.text).not.toContain(NOTE);
    expect(page.buttons()).toContain(OPEN);
  });

  it('shows no answer that comes after another decision was chosen', async () => {
    const page = new PageTest(DecisionNotesPage, AUDITOR, { alert: ALERT_ID });
    await page.click(OPEN);
    const late = page.posted(ALERT_NOTE);
    page.show({ alert: CASE_ID });
    late.flush({ alertId: ALERT_ID, note: NOTE });

    await vi.waitFor(() => expect(page.buttons()).toContain(OPEN));
    expect(page.text).not.toContain(NOTE);
  });

  it('says why nothing was opened, and when there is no note', async () => {
    const page = new PageTest(DecisionNotesPage, AUDITOR, { case: CASE_ID });
    await page.click(OPEN);
    page
      .posted(CASE_NOTES)
      .flush({ errorCode: 'CASE_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
    await vi.waitFor(() => expect(page.text).toContain('The case does not exist.'));

    await page.click(OPEN);
    page.posted(CASE_NOTES).flush({ caseId: CASE_ID, notes: [] });
    await vi.waitFor(() => expect(page.text).toContain('Nobody wrote a note.'));
  });

  it('takes the id of a case or an alert, and nothing else', async () => {
    const page = new PageTest(DecisionNotesPage, AUDITOR, {});
    const navigate = vi.spyOn(page.router, 'navigate').mockResolvedValue(true);
    expect(page.buttons()).toEqual(['Choose']);

    await page.set<HTMLInputElement>('input', 'not an id', 'input');
    await page.click('Choose');
    expect(page.text).toContain('An id is a UUID');
    expect(navigate).not.toHaveBeenCalled();

    await page.set<HTMLSelectElement>('select', 'alert', 'change');
    await page.set<HTMLInputElement>('input', ` ${ALERT_ID} `, 'input');
    await page.click('Choose');
    expect(navigate.mock.calls[0][1]?.queryParams).toEqual({ alert: ALERT_ID });
    expect(page.text).not.toContain('An id is a UUID');
  });
});
