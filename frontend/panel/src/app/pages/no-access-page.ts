import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { StaffSession } from '../auth/staff-session';

@Component({
  selector: 'panel-no-access-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (session.signedIn()) {
      <h1>No access</h1>
      <p>Your account has no staff role for this page.</p>
    } @else {
      <h1>Not signed in</h1>
      <p>The sign-in did not complete, or Keycloak could not be reached.</p>
      <button type="button" (click)="session.signIn()">Sign in</button>
    }
  `,
})
export class NoAccessPage {
  protected readonly session = inject(StaffSession);
}
