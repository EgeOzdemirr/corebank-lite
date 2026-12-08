import {
  ACCOUNTS_PAGE,
  APPROVALS_PAGE,
  pagesFor,
  REVERSALS_PAGE,
  TRANSFERS_PAGE,
} from './navigation';

describe('pagesFor', () => {
  it('opens each page to its roles only', () => {
    expect(pagesFor(['ACCOUNT_ADMIN'])).toEqual([ACCOUNTS_PAGE]);
    expect(pagesFor(['TRANSFER_APPROVE'])).toEqual([
      TRANSFERS_PAGE,
      APPROVALS_PAGE,
      REVERSALS_PAGE,
    ]);
    expect(pagesFor(['TRANSFER_REVERSE'])).toEqual([TRANSFERS_PAGE, REVERSALS_PAGE]);
  });

  it('opens no list to an auditor, whom the services would answer with an empty or refused list', () => {
    expect(pagesFor(['AUDIT_READ', 'TRANSFER_CREATE'])).toEqual([]);
  });
});
