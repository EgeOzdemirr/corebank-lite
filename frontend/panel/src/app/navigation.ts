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

/** The AML pages (ADR-0032); each has pages below it for a single alert or case, for the same roles. */
export const ALERTS_PAGE: PanelPage = {
  path: 'aml-alerts',
  label: 'Alerts',
  roles: ['AML_ANALYST', 'AML_SUPERVISOR'],
};
export const CASES_PAGE: PanelPage = {
  path: 'aml-cases',
  label: 'Cases',
  roles: ['AML_ANALYST', 'AML_SUPERVISOR'],
};

/** Analysts are not told which dismissals are sampled, so the page is not theirs. */
export const DISMISSAL_REVIEWS_PAGE: PanelPage = {
  path: 'aml-dismissal-reviews',
  label: 'Dismissal reviews',
  roles: ['AML_SUPERVISOR'],
};
export const WHITELIST_PAGE: PanelPage = {
  path: 'aml-whitelist',
  label: 'Sanctions whitelist',
  roles: ['AML_ANALYST', 'AML_SUPERVISOR'],
};

/** For auditors, who see no alert or case but may read the reasons of a sampled decision. */
export const DECISION_NOTES_PAGE: PanelPage = {
  path: 'aml-notes',
  label: 'Decision notes',
  roles: ['AUDIT_READ'],
};

/** Reached from an alert or a case, not from the menu: it needs a customer. */
export const CUSTOMER_RISK_PAGE: PanelPage = {
  path: 'aml-customers',
  label: 'Customer risk',
  roles: ['AML_ANALYST', 'AML_SUPERVISOR'],
};

/** The control reports (ADR-0033), read only; the reviewer and auditors see the same. */
export const CONTROLS_PAGE: PanelPage = {
  path: 'itgc-controls',
  label: 'Controls',
  roles: ['ITGC_REVIEWER', 'AUDIT_READ'],
};
export const CONTROL_FINDINGS_PAGE: PanelPage = {
  path: 'itgc-findings',
  label: 'Control findings',
  roles: ['ITGC_REVIEWER', 'AUDIT_READ'],
};

/** Reviewers open reviews and decide, information security decides on the reviewers, auditors read. */
export const ACCESS_REVIEWS_PAGE: PanelPage = {
  path: 'itgc-access-reviews',
  label: 'Access reviews',
  roles: ['ITGC_REVIEWER', 'INFOSEC_OFFICER', 'AUDIT_READ'],
};

/** Reached from a control, not from the menu: it needs a run. */
export const CONTROL_RUN_PAGE: PanelPage = {
  path: 'itgc-runs',
  label: 'Control run',
  roles: ['ITGC_REVIEWER', 'AUDIT_READ'],
};

export const PANEL_PAGES: readonly PanelPage[] = [
  ACCOUNTS_PAGE,
  TRANSFERS_PAGE,
  APPROVALS_PAGE,
  REVERSALS_PAGE,
  AUDIT_PAGE,
  ALERTS_PAGE,
  CASES_PAGE,
  DISMISSAL_REVIEWS_PAGE,
  WHITELIST_PAGE,
  CONTROLS_PAGE,
  CONTROL_FINDINGS_PAGE,
  ACCESS_REVIEWS_PAGE,
  DECISION_NOTES_PAGE,
];

export function pagesFor(grantedRoles: readonly string[]): PanelPage[] {
  return PANEL_PAGES.filter((page) => page.roles.some((role) => grantedRoles.includes(role)));
}
