import { AlertsPage } from './alerts-page';
import { CasesPage } from './cases-page';
import { CustomerRiskPage } from './customer-risk-page';
import { DismissalReviewsPage } from './dismissal-reviews-page';
import { AmlPageTest } from './testing/aml-page-test';
import {
  ALERT_ID,
  alertSummary,
  amlCase,
  CASE_ID,
  CUSTOMER_ID,
  NOTE,
  pageOf,
  pendingCase,
} from './testing/aml-samples';
import { WhitelistEntry } from './whitelist-entry';
import { WhitelistPage } from './whitelist-page';

const ALERTS = '/api/v1/aml/alerts';
const CASES = '/api/v1/aml/cases';
const REVIEWS = '/api/v1/aml/dismissal-reviews';
const WHITELIST = '/api/v1/aml/sanctions-whitelist';

describe('AlertsPage', () => {
  it('opens with the undecided alerts and leads to each alert, customer and case', async () => {
    const page = new AmlPageTest(AlertsPage, ['AML_ANALYST'], {});
    const request = await page.answer(
      ALERTS,
      pageOf(
        alertSummary(),
        alertSummary({ alertId: 'second', customerId: null, caseId: CASE_ID }),
      ),
    );

    expect(request.request.params.get('status')).toBe('NEW');
    expect(page.element.querySelector(`a[href="/aml-alerts/${ALERT_ID}"]`)).not.toBeNull();
    expect(page.element.querySelector(`a[href="/aml-customers/${CUSTOMER_ID}"]`)).not.toBeNull();
    expect(page.element.querySelector(`a[href="/aml-cases/${CASE_ID}"]`)).not.toBeNull();
    expect(page.text).toContain('not known yet');
  });

  it('asks for the chosen status, and for undecided alerts when the address names none', async () => {
    const page = new AmlPageTest(AlertsPage, ['AML_ANALYST'], { status: 'DISMISSED', page: '2' });
    const request = await page.answer(ALERTS, pageOf());
    expect(request.request.params.get('status')).toBe('DISMISSED');
    expect(request.request.params.get('page')).toBe('2');
    expect(page.text).toContain('No alerts on this page.');

    const navigate = vi.spyOn(page.router, 'navigate').mockResolvedValue(true);
    await page.set<HTMLSelectElement>('select', 'IN_CASE', 'change');
    expect(navigate.mock.calls[0][1]?.queryParams).toEqual({ status: 'IN_CASE', page: null });
  });

  it('says why the list cannot be shown', async () => {
    const page = new AmlPageTest(AlertsPage, ['AML_ANALYST'], {});
    await page.fail(ALERTS, 403);

    expect(page.text).toContain('Your roles do not allow this list.');
  });
});

describe('CasesPage', () => {
  it.each([
    ['AML_SUPERVISOR', 'PENDING_CLOSURE'],
    ['AML_ANALYST', 'OPEN'],
  ])('opens for %s with the cases that wait for them', async (role, status) => {
    const page = new AmlPageTest(CasesPage, [role], {});
    const request = await page.answer(CASES, pageOf(pendingCase(), amlCase({ customerId: null })));

    expect(request.request.params.get('status')).toBe(status);
    expect(page.text).toContain('FALSE_POSITIVE');
    expect(page.text).toContain('you');
    expect(page.element.querySelector(`a[href="/aml-cases/${CASE_ID}"]`)).not.toBeNull();
  });

  it('shows the chosen status', async () => {
    const page = new AmlPageTest(CasesPage, ['AML_SUPERVISOR'], { status: 'CLOSED' });
    const request = await page.answer(CASES, pageOf());
    expect(request.request.params.get('status')).toBe('CLOSED');

    const navigate = vi.spyOn(page.router, 'navigate').mockResolvedValue(true);
    await page.set<HTMLSelectElement>('select', 'OPEN', 'change');
    expect(navigate).toHaveBeenCalled();
  });
});

describe('DismissalReviewsPage', () => {
  it.each([
    ['Uphold', 'UPHELD', 'Dismissal upheld.'],
    ['Overturn', 'OVERTURNED', 'the alert is new again'],
  ])('%s sends the verdict and reads the sample again', async (button, verdict, message) => {
    const page = new AmlPageTest(DismissalReviewsPage, ['AML_SUPERVISOR'], {});
    await page.answer(REVIEWS, pageOf({ alert: alertSummary(), dismissal: null }));

    await page.click(button);
    await page.click(`Yes, ${button.toLowerCase()}`);
    const sent = page.posted(`${ALERTS}/${ALERT_ID}/dismissal-review`);
    expect(sent.request.body).toEqual({ verdict });
    sent.flush({});
    await page.answer(REVIEWS, pageOf());

    expect(page.text).toContain(message);
    expect(page.text).toContain('No dismissals wait for a review.');
  });
});

describe('WhitelistPage', () => {
  function entry(status: WhitelistEntry['status']): WhitelistEntry {
    return {
      whitelistEntryId: 'w1',
      accountId: 'b1111111-0000-4000-8000-000000000001',
      listSource: 'OFAC_SDN',
      listEntryId: 'SDN-1001',
      alertId: ALERT_ID,
      reasonCode: 'DIFFERENT_BIRTH_DATE',
      validityDays: 90,
      status,
      proposedBy: 'analyst-subject',
      proposedAt: '2026-12-22T10:00:00Z',
      decidedBy: null,
      revokedBy: null,
      endsAt: null,
    };
  }
  const list = (...entries: WhitelistEntry[]) => ({
    entries,
    page: 0,
    size: 20,
    totalEntries: entries.length,
  });

  it.each<[WhitelistEntry['status'], string, string]>([
    ['PROPOSED', 'Approve', 'approval'],
    ['PROPOSED', 'Reject', 'rejection'],
    ['APPROVED', 'Revoke', 'revocation'],
  ])('lets a supervisor decide on a %s entry: %s', async (status, button, path) => {
    const page = new AmlPageTest(WhitelistPage, ['AML_SUPERVISOR'], { status });
    await page.answer(WHITELIST, list(entry(status)));

    await page.click(button);
    await page.click(`Yes, ${button.toLowerCase()}`);
    page.posted(`${WHITELIST}/w1/${path}`).flush(entry(status));
    await page.answer(WHITELIST, list());

    expect(page.text).toContain('No whitelist entries on this page.');
    expect(page.element.querySelector('[role=status]')).not.toBeNull();
  });

  it('shows an analyst the entries that wait, without a decision, and opens a note for a reason', async () => {
    const page = new AmlPageTest(WhitelistPage, ['AML_ANALYST'], {});
    const request = await page.answer(WHITELIST, list(entry('PROPOSED')));
    expect(request.request.params.get('status')).toBe('PROPOSED');
    expect(page.buttons()).toEqual(['Open…']);

    await page.click('Open…');
    await page.choose('DECISION_REVIEW');
    await page.click('Open');
    page.posted(`${WHITELIST}/w1/note-reveals`).flush({ whitelistEntryId: 'w1', note: NOTE });

    await vi.waitFor(() => expect(page.text).toContain(NOTE));
  });
});

describe('CustomerRiskPage', () => {
  const url = `/api/v1/aml/customers/${CUSTOMER_ID}/risk-score`;

  it('shows the score with what each alert adds, digit for digit', async () => {
    const page = new AmlPageTest(CustomerRiskPage, ['AML_ANALYST'], { customerId: CUSTOMER_ID });
    await page.answer(url, {
      customerId: CUSTOMER_ID,
      modelVersion: 3,
      calculatedAt: '2026-12-22T03:00:00Z',
      score: '1.50',
      contributions: [
        {
          alertId: ALERT_ID,
          ruleId: 'R05',
          ruleVersion: 2,
          weight: '2.00',
          detectedAt: '2026-12-01T10:00:00Z',
          decay: '0.7500',
          contribution: '1.50',
        },
      ],
    });

    expect(page.text).toContain('Score 1.50, calculated');
    expect(page.text).toContain('0.7500');
  });

  it.each([
    [404, 'No score is kept for this customer'],
    [403, 'Your roles do not allow this list.'],
  ])('explains a %i', async (status, message) => {
    const page = new AmlPageTest(CustomerRiskPage, ['AML_ANALYST'], { customerId: CUSTOMER_ID });
    await page.fail(url, status);

    expect(page.text).toContain(message);
  });
});
