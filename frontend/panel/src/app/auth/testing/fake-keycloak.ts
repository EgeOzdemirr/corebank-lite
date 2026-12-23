import { Provider, signal, WritableSignal } from '@angular/core';
import { KEYCLOAK_EVENT_SIGNAL, KeycloakEvent, KeycloakEventType } from 'keycloak-angular';
import Keycloak from 'keycloak-js';

/** The part of keycloak-js the panel uses, with the sign-in state and roles a test chooses. */
export class FakeKeycloak {
  authenticated: boolean;
  realmAccess: { roles: string[] } | undefined;
  token: string | undefined = 'access-token';
  subject: string | undefined = 'own-subject';
  readonly updateToken = vi.fn(async () => false);
  readonly login = vi.fn(async () => undefined);
  readonly logout = vi.fn(async () => undefined);
  readonly events: WritableSignal<KeycloakEvent>;

  constructor(realmRoles: string[] | undefined, authenticated = true) {
    this.authenticated = authenticated;
    this.realmAccess = realmRoles === undefined ? undefined : { roles: realmRoles };
    this.events = signal<KeycloakEvent>({ type: KeycloakEventType.Ready, args: authenticated });
  }

  providers(): Provider[] {
    return [
      { provide: Keycloak, useValue: this },
      { provide: KEYCLOAK_EVENT_SIGNAL, useValue: this.events },
    ];
  }

  /** As keycloak-js does after a refresh: new roles, then an event. */
  refreshWithRoles(realmRoles: string[]): void {
    this.realmAccess = { roles: realmRoles };
    this.events.set({ type: KeycloakEventType.AuthRefreshSuccess });
  }
}
