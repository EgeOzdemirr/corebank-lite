import { Route, Routes } from '@angular/router';
import { NO_ACCESS_PATH, requireAnyRole } from './auth/staff-guard';
import { STAFF_ROLES } from './auth/staff-role';
import {
  ACCOUNTS_PAGE,
  APPROVALS_PAGE,
  AUDIT_PAGE,
  PanelPage,
  REVERSALS_PAGE,
  TRANSFERS_PAGE,
} from './navigation';
import { HomePage } from './pages/home-page';
import { NoAccessPage } from './pages/no-access-page';

const TITLE = 'corebank-lite panel';

/** A page loaded on first visit, opened only for its roles. */
function guarded(page: PanelPage, loadComponent: Route['loadComponent']): Route {
  return {
    path: page.path,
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
  { path: NO_ACCESS_PATH, component: NoAccessPage, title: `No access - ${TITLE}` },
  { path: '**', redirectTo: '' },
];
