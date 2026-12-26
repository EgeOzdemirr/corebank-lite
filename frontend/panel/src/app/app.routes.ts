import { Route, Routes } from '@angular/router';
import { NO_ACCESS_PATH, requireAnyRole } from './auth/staff-guard';
import { STAFF_ROLES } from './auth/staff-role';
import {
  ACCESS_REVIEWS_PAGE,
  ACCOUNTS_PAGE,
  ALERTS_PAGE,
  APPROVALS_PAGE,
  AUDIT_PAGE,
  CASES_PAGE,
  CONTROL_FINDINGS_PAGE,
  CONTROL_RUN_PAGE,
  CONTROLS_PAGE,
  CUSTOMER_RISK_PAGE,
  DECISION_NOTES_PAGE,
  DISMISSAL_REVIEWS_PAGE,
  PanelPage,
  REVERSALS_PAGE,
  TRANSFERS_PAGE,
  WHITELIST_PAGE,
} from './navigation';
import { HomePage } from './pages/home-page';
import { NoAccessPage } from './pages/no-access-page';

const TITLE = 'corebank-lite panel';

/** A page loaded on first visit, opened only for its roles; below is the parameter of a page about one item. */
function guarded(page: PanelPage, loadComponent: Route['loadComponent'], below = ''): Route {
  return {
    path: `${page.path}${below}`,
    loadComponent,
    canActivate: [requireAnyRole(...page.roles)],
    title: `${page.label} - ${TITLE}`,
  };
}

export const routes: Routes = [
  { path: '', component: HomePage, canActivate: [requireAnyRole(...STAFF_ROLES)], title: TITLE },
  guarded(ACCOUNTS_PAGE, () =>
    import('./accounts/accounts-page').then((page) => page.AccountsPage),
  ),
  guarded(TRANSFERS_PAGE, () =>
    import('./transfers/transfers-page').then((page) => page.TransfersPage),
  ),
  guarded(APPROVALS_PAGE, () =>
    import('./approvals/approvals-page').then((page) => page.ApprovalsPage),
  ),
  guarded(REVERSALS_PAGE, () =>
    import('./reversals/reversals-page').then((page) => page.ReversalsPage),
  ),
  guarded(AUDIT_PAGE, () => import('./audit/audit-page').then((page) => page.AuditPage)),
  guarded(ALERTS_PAGE, () => import('./aml/alerts-page').then((page) => page.AlertsPage)),
  guarded(
    ALERTS_PAGE,
    () => import('./aml/alert-page').then((page) => page.AlertPage),
    '/:alertId',
  ),
  guarded(CASES_PAGE, () => import('./aml/cases-page').then((page) => page.CasesPage)),
  guarded(CASES_PAGE, () => import('./aml/case-page').then((page) => page.CasePage), '/:caseId'),
  guarded(DISMISSAL_REVIEWS_PAGE, () =>
    import('./aml/dismissal-reviews-page').then((page) => page.DismissalReviewsPage),
  ),
  guarded(WHITELIST_PAGE, () => import('./aml/whitelist-page').then((page) => page.WhitelistPage)),
  guarded(
    CUSTOMER_RISK_PAGE,
    () => import('./aml/customer-risk-page').then((page) => page.CustomerRiskPage),
    '/:customerId',
  ),
  guarded(CONTROLS_PAGE, () => import('./itgc/controls-page').then((page) => page.ControlsPage)),
  guarded(
    CONTROLS_PAGE,
    () => import('./itgc/control-page').then((page) => page.ControlPage),
    '/:controlId',
  ),
  guarded(
    CONTROL_RUN_PAGE,
    () => import('./itgc/run-page').then((page) => page.RunPage),
    '/:runId',
  ),
  guarded(CONTROL_FINDINGS_PAGE, () =>
    import('./itgc/findings-page').then((page) => page.FindingsPage),
  ),
  guarded(ACCESS_REVIEWS_PAGE, () =>
    import('./itgc/access-reviews-page').then((page) => page.AccessReviewsPage),
  ),
  guarded(
    ACCESS_REVIEWS_PAGE,
    () => import('./itgc/access-review-page').then((page) => page.AccessReviewPage),
    '/:reviewId',
  ),
  guarded(DECISION_NOTES_PAGE, () =>
    import('./aml/decision-notes-page').then((page) => page.DecisionNotesPage),
  ),
  { path: NO_ACCESS_PATH, component: NoAccessPage, title: `No access - ${TITLE}` },
  { path: '**', redirectTo: '' },
];
