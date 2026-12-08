import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { StaffSession } from './auth/staff-session';
import { pagesFor } from './navigation';

/** The frame around every page: the pages the person's roles open, their panel roles, and the way out. */
@Component({
  selector: 'panel-root',
  imports: [RouterLink, RouterLinkActive, RouterOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './app.css',
  template: `
    <header class="bar">
      <a class="product" routerLink="/">corebank-lite</a>
      @if (session.signedIn()) {
        <nav class="pages" aria-label="Panel pages">
          @for (page of pages(); track page.path) {
            <a [routerLink]="['/', page.path]" routerLinkActive="current">{{ page.label }}</a>
          }
        </nav>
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
  protected readonly pages = computed(() => pagesFor(this.session.roles()));
}
