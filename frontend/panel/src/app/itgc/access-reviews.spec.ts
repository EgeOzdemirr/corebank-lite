import { PageTest } from '../testing/page-test';
import { AccessReview, ReviewedAccount } from './access-review';
import { AccessReviewPage } from './access-review-page';
import { AccessReviewsPage } from './access-reviews-page';

const REVIEWS = '/api/v1/itgc/access-reviews';
const REVIEW = `${REVIEWS}/r1`;
const REASON = 'Works on transfers every day.';

/** FakeKeycloak signs in as this account. */
const ME = 'own-subject';

function account(id: string, overrides: Partial<ReviewedAccount> = {}): ReviewedAccount {
  return {
    accountId: id,
    login: `login-${id}`,
    enabled: true,
    realmRoles: ['TRANSFER_APPROVE'],
    employeeId: `E-${id}`,
    title: 'Checker',
    decision: null,
    ...overrides,
  };
}

const REVIEWER_ACCOUNT = account(ME, { realmRoles: ['ITGC_REVIEWER'], employeeId: 'E-1' });
const OFFICER_ACCOUNT = account(ME, { realmRoles: ['INFOSEC_OFFICER'], employeeId: 'E-1' });

function review(...accounts: ReviewedAccount[]): AccessReview {
  return {
    id: 'r1',
    status: 'OPEN',
    openedBy: ME,
    openedAt: '2026-12-26T09:00:00Z',
    accounts,
  };
}

function open(roles: string[]): PageTest<AccessReviewPage> {
  return new PageTest(AccessReviewPage, roles, { reviewId: 'r1' });
}

/** The logins a page offers a decision on. */
function offered(page: PageTest<unknown>): string[] {
  return [...page.element.querySelectorAll('tbody tr')]
    .filter((row) => row.querySelector('panel-access-decision-form') !== null)
    .map((row) => row.querySelector('td')?.textContent?.trim() ?? '');
}

describe('AccessReviewsPage', () => {
  const list = {
    reviews: [
      {
        id: 'r1',
        openedBy: ME,
        openedAt: '2026-12-26T09:00:00Z',
        status: 'OPEN',
        accountCount: 21,
        decidedCount: 3,
        removalCount: 1,
      },
    ],
  };

  it('lists the reviews and lets a control reviewer open the next one', async () => {
    const page = new PageTest(AccessReviewsPage, ['ITGC_REVIEWER'], {});
    await page.answer(REVIEWS, list);
    expect(page.element.querySelector('a[href="/itgc-access-reviews/r1"]')).not.toBeNull();
    expect(page.text).toContain('you');

    const navigate = vi.spyOn(page.router, 'navigate').mockResolvedValue(true);
    await page.click('Open a review');
    await page.click('Yes, open a review');
    page.posted(REVIEWS).flush(review());
    await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith(['/itgc-access-reviews', 'r1']));
  });

  it('stays where it is when no review could be opened', async () => {
    const page = new PageTest(AccessReviewsPage, ['ITGC_REVIEWER'], {});
    await page.answer(REVIEWS, { reviews: [] });
    expect(page.text).toContain('No access review has been opened yet.');

    const navigate = vi.spyOn(page.router, 'navigate');
    await page.click('Open a review');
    await page.click('Yes, open a review');
    page.posted(REVIEWS).flush({}, { status: 503, statusText: 'Unavailable' });
    await vi.waitFor(() => expect(page.element.querySelector('[role=alert]')).not.toBeNull());
    expect(navigate).not.toHaveBeenCalled();
  });

  it.each(['INFOSEC_OFFICER', 'AUDIT_READ'])('opens no review for %s', async (role) => {
    const page = new PageTest(AccessReviewsPage, [role], {});
    await page.answer(REVIEWS, list);

    expect(page.buttons()).toEqual([]);
  });
});

describe('AccessReviewPage', () => {
  const secondOfMine = account('mine-too', { employeeId: 'E-1' });
  const otherReviewer = account('reviewer', { realmRoles: ['ITGC_REVIEWER'] });
  const decided = account('decided', {
    decision: {
      verdict: 'REMOVE',
      reason: 'Left the team in November.',
      decidedBy: 'somebody',
      decidedAt: '2026-12-26T10:00:00Z',
    },
  });

  it('offers a control reviewer everybody but themselves, the reviewers and the decided', async () => {
    const page = open(['ITGC_REVIEWER']);
    const nobodys = account('ghost', { employeeId: null, title: null, enabled: false });
    await page.answer(
      REVIEW,
      review(REVIEWER_ACCOUNT, secondOfMine, otherReviewer, decided, account('a'), nobodys),
    );

    expect(offered(page)).toEqual(['login-a', 'login-ghost disabled']);
    expect(page.text).toContain('Decided: 1 of 6. For you to decide: 2.');
    expect(page.text).toContain('Left the team in November.');
    expect(page.text).toContain("nobody's");
  });

  it('offers information security the reviewers only', async () => {
    const page = open(['INFOSEC_OFFICER']);
    await page.answer(REVIEW, review(OFFICER_ACCOUNT, otherReviewer, account('a')));

    expect(offered(page)).toEqual(['login-reviewer']);
  });

  it.each([
    ['an auditor', ['AUDIT_READ'], review(account(ME), account('a'))],
    ['somebody who is not in the review', ['ITGC_REVIEWER'], review(account('a'))],
    [
      'a review that was replaced',
      ['ITGC_REVIEWER'],
      { ...review(REVIEWER_ACCOUNT, account('a')), status: 'SUPERSEDED' as const },
    ],
  ])('offers nothing for %s', async (_, roles, shown) => {
    const page = open(roles);
    await page.answer(REVIEW, shown);

    expect(offered(page)).toEqual([]);
    expect(page.text).toContain('not decided');
  });

  it.each([
    ['Keep', 'KEEP'],
    ['Recommend removal', 'REMOVE'],
  ])('%s sends the verdict with its reason and reads the review again', async (label, verdict) => {
    const page = open(['ITGC_REVIEWER']);
    await page.answer(REVIEW, review(REVIEWER_ACCOUNT, account('a')));

    await page.click(`${label}…`);
    await page.type('too short');
    expect(page.element.querySelector<HTMLButtonElement>('[type=submit]')?.disabled).toBe(true);
    await page.type(REASON);
    await page.click(label);
    const sent = page.posted(`${REVIEW}/accounts/a/decision`);
    expect(sent.request.body).toEqual({ verdict, reason: REASON });
    sent.flush({});
    await page.answer(REVIEW, review(REVIEWER_ACCOUNT, decided));

    expect(page.text).toContain(`login-a: ${verdict} recorded.`);
    expect(offered(page)).toEqual([]);
  });

  it('keeps what was written when the service refuses it', async () => {
    const page = open(['ITGC_REVIEWER']);
    const shown = review(REVIEWER_ACCOUNT, account('a'));
    await page.answer(REVIEW, shown);
    await page.click('Keep…');
    await page.type(REASON);
    await page.click('Keep');
    page
      .posted(`${REVIEW}/accounts/a/decision`)
      .flush({ errorCode: 'OWN_ACCESS' }, { status: 403, statusText: 'Forbidden' });
    await page.answer(REVIEW, shown);

    expect(page.text).toContain('Nobody decides on their own access');
    expect(page.element.querySelector('textarea')?.value).toBe(REASON);
  });

  it('shows only the accounts that wait for the person, on request', async () => {
    const page = open(['ITGC_REVIEWER']);
    await page.answer(REVIEW, review(REVIEWER_ACCOUNT, decided, account('a')));
    expect(page.element.querySelectorAll('tbody tr')).toHaveLength(3);

    page.element.querySelector<HTMLInputElement>('input[type=checkbox]')?.click();
    await page.fixture.whenStable();
    expect(page.element.querySelectorAll('tbody tr')).toHaveLength(1);
  });

  it('says why a review cannot be shown', async () => {
    const page = open(['AUDIT_READ']);
    await page.fail(REVIEW, 404);

    expect(page.text).toContain('Nothing was found at this address.');
  });
});
