import { ACCOUNTS_PAGE, pagesFor, TRANSFERS_PAGE } from './navigation';

describe('pagesFor', () => {
  it('opens the accounts to account administrators and the transfers to checkers and reversers', () => {
    expect(pagesFor(['ACCOUNT_ADMIN'])).toEqual([ACCOUNTS_PAGE]);
    expect(pagesFor(['TRANSFER_APPROVE'])).toEqual([TRANSFERS_PAGE]);
    expect(pagesFor(['TRANSFER_REVERSE', 'ACCOUNT_ADMIN'])).toEqual([
      ACCOUNTS_PAGE,
      TRANSFERS_PAGE,
    ]);
  });

  it('opens neither list to an auditor, whom the services would answer with an empty or refused list', () => {
    expect(pagesFor(['AUDIT_READ', 'TRANSFER_CREATE'])).toEqual([]);
  });
});
