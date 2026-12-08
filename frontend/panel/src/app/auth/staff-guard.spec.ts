import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { FakeKeycloak } from './testing/fake-keycloak';
import { requireAnyRole } from './staff-guard';

async function guardDecisionFor(keycloak: FakeKeycloak): Promise<boolean | UrlTree> {
  TestBed.configureTestingModule({ providers: keycloak.providers() });
  const guard = requireAnyRole('ACCOUNT_ADMIN', 'AUDIT_READ');
  const decision = TestBed.runInInjectionContext(() =>
    guard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot),
  );
  return (await decision) as boolean | UrlTree;
}

describe('requireAnyRole', () => {
  it('opens the route for a holder of one of the roles', async () => {
    expect(await guardDecisionFor(new FakeKeycloak(['AUDIT_READ']))).toBe(true);
  });

  it('sends a person without any of the roles to the no-access page', async () => {
    const decision = await guardDecisionFor(new FakeKeycloak(['TRANSFER_APPROVE']));

    expect(TestBed.inject(Router).serializeUrl(decision as UrlTree)).toBe('/no-access');
  });

  it('sends a person who is not signed in to the no-access page, whatever the stale roles say', async () => {
    const decision = await guardDecisionFor(new FakeKeycloak(['AUDIT_READ'], false));

    expect(TestBed.inject(Router).serializeUrl(decision as UrlTree)).toBe('/no-access');
  });
});
