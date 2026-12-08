/**
 * The realm roles that have work in the panel. Keycloak lets only holders of one of them sign in, and a panel token
 * carries nothing else (ADR-0020); the spec checks this list against the realm's scope mapping.
 */
export const STAFF_ROLES = [
  'TRANSFER_APPROVE',
  'TRANSFER_REVERSE',
  'ACCOUNT_ADMIN',
  'AUDIT_READ',
] as const;

export type StaffRole = (typeof STAFF_ROLES)[number];

export const STAFF_ROLE_DUTIES: Readonly<Record<StaffRole, string>> = {
  TRANSFER_APPROVE: 'Approve or reject transfers and reversals that wait for a second person',
  TRANSFER_REVERSE: 'Request the reversal of a posted transfer',
  ACCOUNT_ADMIN: 'See every account and its balance',
  AUDIT_READ: 'Read the audit records, with IBANs and names masked',
};

export function staffRolesAmong(grantedRoles: readonly string[]): StaffRole[] {
  return STAFF_ROLES.filter((role) => grantedRoles.includes(role));
}

export function holdsAnyOf(
  grantedRoles: readonly string[],
  requiredRoles: readonly StaffRole[],
): boolean {
  return requiredRoles.some((role) => grantedRoles.includes(role));
}
