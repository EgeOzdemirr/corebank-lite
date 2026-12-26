import { computed, DOCUMENT, inject, Injectable } from '@angular/core';
import { KEYCLOAK_EVENT_SIGNAL } from 'keycloak-angular';
import Keycloak from 'keycloak-js';
import { StaffRole, staffRolesAmong } from './staff-role';

/** The signed-in member of staff as the panel sees them: whether they are signed in, and their panel roles. */
@Injectable({ providedIn: 'root' })
export class StaffSession {
  private readonly keycloak = inject(Keycloak);
  private readonly keycloakEvents = inject(KEYCLOAK_EVENT_SIGNAL);
  private readonly document = inject(DOCUMENT);

  // Read again after every Keycloak event (sign-in, token refresh, sign-out), which may change both.
  readonly signedIn = computed(() => {
    this.keycloakEvents();
    return this.keycloak.authenticated === true;
  });

  readonly roles = computed<readonly StaffRole[]>(() => {
    this.keycloakEvents();
    return staffRolesAmong(this.keycloak.realmAccess?.roles ?? []);
  });

  /** The person's id, as the services record it: who took a case, who proposed its closure. */
  readonly userId = computed(() => {
    this.keycloakEvents();
    return this.keycloak.subject;
  });

  isMe(staffId: string | null): boolean {
    return staffId !== null && staffId === this.userId();
  }

  /** Staff are shown by id, as the services record them; names are not looked up. */
  label(staffId: string | null): string {
    if (staffId === null) {
      return '-';
    }
    return this.isMe(staffId) ? 'you' : staffId;
  }

  signIn(): Promise<void> {
    return this.keycloak.login();
  }

  /** Ends the Keycloak session too, so the next visit asks for the password again. */
  signOut(): Promise<void> {
    return this.keycloak.logout({ redirectUri: `${this.document.location.origin}/` });
  }
}
