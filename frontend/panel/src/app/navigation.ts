import { StaffRole } from './auth/staff-role';

/** A page of the panel: where it is, what the menu calls it, and which roles may open it. */
export interface PanelPage {
  readonly path: string;
  readonly label: string;
  readonly roles: readonly StaffRole[];
}

/** Each page's roles are those whose list the services answer in full (ADR-0012); the routes use the same lists. */
export const ACCOUNTS_PAGE: PanelPage = {
  path: 'accounts',
  label: 'Accounts',
  roles: ['ACCOUNT_ADMIN'],
};
export const TRANSFERS_PAGE: PanelPage = {
  path: 'transfers',
  label: 'Transfers',
  roles: ['TRANSFER_APPROVE', 'TRANSFER_REVERSE'],
};

export const APPROVALS_PAGE: PanelPage = {
  path: 'approvals',
  label: 'Approvals',
  roles: ['TRANSFER_APPROVE'],
};
export const REVERSALS_PAGE: PanelPage = {
  path: 'reversals',
  label: 'Reversals',
  roles: ['TRANSFER_APPROVE', 'TRANSFER_REVERSE'],
};

/** Not 'audit': the panel's server and the development proxy send /audit/ to the gateway (ADR-0022). */
export const AUDIT_PAGE: PanelPage = {
  path: 'audit-trail',
  label: 'Audit trail',
  roles: ['AUDIT_READ'],
};

export const PANEL_PAGES: readonly PanelPage[] = [
  ACCOUNTS_PAGE,
  TRANSFERS_PAGE,
  APPROVALS_PAGE,
  REVERSALS_PAGE,
  AUDIT_PAGE,
];

export function pagesFor(grantedRoles: readonly string[]): PanelPage[] {
  return PANEL_PAGES.filter((page) => page.roles.some((role) => grantedRoles.includes(role)));
}
