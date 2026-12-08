import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { StaffSession } from './auth/staff-session';

/** The frame around every page: who is signed in, with which panel roles, and the way out. */
@Component({
  selector: 'panel-root',
  imports: [RouterOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './app.css',
  template: `
    <header class="bar">
      <span class="product">corebank-lite</span>
      @if (session.signedIn()) {
        <ul class="roles" aria-label="Your panel roles">
          @for (role of session.roles(); track role) {
            <li>{{ role }}</li>
          }
        </ul>
        <button type="button" (click)="session.signOut()">Sign out</button>
      }
    </header>
    <main>
      <router-outlet />
    </main>
  `,
})
export class App {
  protected readonly session = inject(StaffSession);
}
