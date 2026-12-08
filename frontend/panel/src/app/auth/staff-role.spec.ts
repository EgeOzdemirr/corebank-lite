import realm from '../../../../../infra/keycloak/realm-export.json';
import { holdsAnyOf, STAFF_ROLE_DUTIES, STAFF_ROLES, staffRolesAmong } from './staff-role';

describe('staff roles', () => {
  it('are exactly the roles a corebank-panel token may carry', () => {
    const panelScope = realm.scopeMappings.find((mapping) => mapping.client === 'corebank-panel');

    expect([...STAFF_ROLES].sort()).toEqual([...(panelScope?.roles ?? [])].sort());
  });

  it('each have a duty to show', () => {
    expect(Object.keys(STAFF_ROLE_DUTIES).sort()).toEqual([...STAFF_ROLES].sort());
  });

  it('are picked out of the granted roles in a fixed order, ignoring the rest', () => {
    expect(staffRolesAmong(['default-roles-corebank', 'AUDIT_READ', 'TRANSFER_APPROVE'])).toEqual([
      'TRANSFER_APPROVE',
      'AUDIT_READ',
    ]);
  });

  it('grant access when one of the required roles is held', () => {
    expect(holdsAnyOf(['AUDIT_READ'], ['ACCOUNT_ADMIN', 'AUDIT_READ'])).toBe(true);
    expect(holdsAnyOf(['TRANSFER_CREATE'], ['ACCOUNT_ADMIN', 'AUDIT_READ'])).toBe(false);
    expect(holdsAnyOf([], STAFF_ROLES)).toBe(false);
  });
});
