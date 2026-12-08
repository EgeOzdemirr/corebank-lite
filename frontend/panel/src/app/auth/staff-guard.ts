import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { createAuthGuard } from 'keycloak-angular';
import { holdsAnyOf, StaffRole } from './staff-role';

export const NO_ACCESS_PATH = 'no-access';

/**
 * Lets a route open only for a signed-in person who holds one of the roles. The services check every request again;
 * this only keeps people away from pages whose data they would be refused.
 */
export function requireAnyRole(...requiredRoles: readonly StaffRole[]): CanActivateFn {
  return createAuthGuard<CanActivateFn>(async (_route, _state, { authenticated, grantedRoles }) =>
    authenticated && holdsAnyOf(grantedRoles.realmRoles, requiredRoles)
      ? true
      : inject(Router).createUrlTree(['/', NO_ACCESS_PATH]),
  );
}
