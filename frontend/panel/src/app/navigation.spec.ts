import developmentProxy from '../../proxy.conf.json';
import { GATEWAY_PATHS } from './app.config';
import {
  ACCOUNTS_PAGE,
  APPROVALS_PAGE,
  AUDIT_PAGE,
  PANEL_PAGES,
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
    expect(pagesFor(['AUDIT_READ'])).toEqual([AUDIT_PAGE]);
  });

  it('opens no page to a role without work in the panel', () => {
    expect(pagesFor(['TRANSFER_CREATE', 'USER_ADMIN'])).toEqual([]);
  });

  it('never gives a page an address that the server or the development proxy sends to the gateway', () => {
    const proxied = Object.keys(developmentProxy);
    for (const page of PANEL_PAGES) {
      expect(GATEWAY_PATHS.test(`/${page.path}/`)).toBe(false);
      expect(proxied.filter((prefix) => `/${page.path}/`.startsWith(prefix))).toEqual([]);
      expect(proxied.filter((prefix) => `/${page.path}`.startsWith(prefix))).toEqual([]);
    }
  });
});
