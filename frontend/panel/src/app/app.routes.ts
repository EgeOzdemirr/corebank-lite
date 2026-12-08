import { Routes } from '@angular/router';
import { NO_ACCESS_PATH, requireAnyRole } from './auth/staff-guard';
import { STAFF_ROLES } from './auth/staff-role';
import { ACCOUNTS_PAGE, TRANSFERS_PAGE } from './navigation';
import { HomePage } from './pages/home-page';
import { NoAccessPage } from './pages/no-access-page';

const TITLE = 'corebank-lite panel';

export const routes: Routes = [
  { path: '', component: HomePage, canActivate: [requireAnyRole(...STAFF_ROLES)], title: TITLE },
  {
    path: ACCOUNTS_PAGE.path,
    loadComponent: () => import('./accounts/accounts-page').then((page) => page.AccountsPage),
    canActivate: [requireAnyRole(...ACCOUNTS_PAGE.roles)],
    title: `${ACCOUNTS_PAGE.label} - ${TITLE}`,
  },
  {
    path: TRANSFERS_PAGE.path,
    loadComponent: () => import('./transfers/transfers-page').then((page) => page.TransfersPage),
    canActivate: [requireAnyRole(...TRANSFERS_PAGE.roles)],
    title: `${TRANSFERS_PAGE.label} - ${TITLE}`,
  },
  { path: NO_ACCESS_PATH, component: NoAccessPage, title: `No access - ${TITLE}` },
  { path: '**', redirectTo: '' },
];
