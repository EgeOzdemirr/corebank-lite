import { Routes } from '@angular/router';
import { NO_ACCESS_PATH, requireAnyRole } from './auth/staff-guard';
import { STAFF_ROLES } from './auth/staff-role';
import { HomePage } from './pages/home-page';
import { NoAccessPage } from './pages/no-access-page';

export const routes: Routes = [
  {
    path: '',
    component: HomePage,
    canActivate: [requireAnyRole(...STAFF_ROLES)],
    title: 'corebank-lite panel',
  },
  { path: NO_ACCESS_PATH, component: NoAccessPage, title: 'No access - corebank-lite panel' },
  { path: '**', redirectTo: '' },
];
