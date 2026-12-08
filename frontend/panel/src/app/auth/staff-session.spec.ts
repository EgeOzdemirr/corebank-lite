import { DOCUMENT } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FakeKeycloak } from './testing/fake-keycloak';
import { StaffSession } from './staff-session';

function sessionWith(keycloak: FakeKeycloak): StaffSession {
  TestBed.configureTestingModule({ providers: keycloak.providers() });
  return TestBed.inject(StaffSession);
}

describe('StaffSession', () => {
  it('shows only the panel roles of the token', () => {
    const session = sessionWith(
      new FakeKeycloak(['offline_access', 'ACCOUNT_ADMIN', 'TRANSFER_APPROVE']),
    );

    expect(session.signedIn()).toBe(true);
    expect(session.roles()).toEqual(['TRANSFER_APPROVE', 'ACCOUNT_ADMIN']);
  });

  it('reads the roles again after a token refresh', () => {
    const keycloak = new FakeKeycloak(['AUDIT_READ']);
    const session = sessionWith(keycloak);
    expect(session.roles()).toEqual(['AUDIT_READ']);

    keycloak.refreshWithRoles(['TRANSFER_REVERSE']);

    expect(session.roles()).toEqual(['TRANSFER_REVERSE']);
  });

  it('has no roles when nobody is signed in', () => {
    const session = sessionWith(new FakeKeycloak(undefined, false));

    expect(session.signedIn()).toBe(false);
    expect(session.roles()).toEqual([]);
  });

  it('signs out of Keycloak and comes back to the panel', async () => {
    const keycloak = new FakeKeycloak(['AUDIT_READ']);
    const session = sessionWith(keycloak);
    const origin = TestBed.inject(DOCUMENT).location.origin;

    await session.signOut();

    expect(keycloak.logout).toHaveBeenCalledWith({ redirectUri: `${origin}/` });
  });

  it('signs in through Keycloak', async () => {
    const keycloak = new FakeKeycloak(undefined, false);

    await sessionWith(keycloak).signIn();

    expect(keycloak.login).toHaveBeenCalled();
  });
});
