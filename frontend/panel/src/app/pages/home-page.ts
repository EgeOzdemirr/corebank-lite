import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { StaffSession } from '../auth/staff-session';
import { STAFF_ROLE_DUTIES } from '../auth/staff-role';

@Component({
  selector: 'panel-home-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Management panel</h1>
    <p>You are signed in with these roles:</p>
    <dl class="duties">
      @for (role of session.roles(); track role) {
        <dt>{{ role }}</dt>
        <dd>{{ duties[role] }}</dd>
      }
    </dl>
  `,
})
export class HomePage {
  protected readonly session = inject(StaffSession);
  protected readonly duties = STAFF_ROLE_DUTIES;
}
