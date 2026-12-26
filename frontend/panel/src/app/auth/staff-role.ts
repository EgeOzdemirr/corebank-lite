/**
 * The realm roles that have work in the panel. Keycloak lets only holders of one of them sign in, and a panel token
 * carries nothing else (ADR-0020); the spec checks this list against the realm's scope mapping.
 */
export const STAFF_ROLES = [
  'TRANSFER_APPROVE',
  'TRANSFER_REVERSE',
  'ACCOUNT_ADMIN',
  'AUDIT_READ',
  'AML_ANALYST',
  'AML_SUPERVISOR',
  'ITGC_REVIEWER',
  'INFOSEC_OFFICER',
] as const;

export type StaffRole = (typeof STAFF_ROLES)[number];

export const STAFF_ROLE_DUTIES: Readonly<Record<StaffRole, string>> = {
  TRANSFER_APPROVE: 'Approve or reject transfers and reversals that wait for a second person',
  TRANSFER_REVERSE: 'Request the reversal of a posted transfer',
  ACCOUNT_ADMIN: 'See every account and its balance',
  AUDIT_READ:
    'Read the audit records, with IBANs and names masked, the control reports and the notes of sampled decisions',
  AML_ANALYST: 'Dismiss alerts, work cases and propose how they close',
  AML_SUPERVISOR: 'Approve what an analyst proposes, and review a sample of dismissed alerts',
  ITGC_REVIEWER:
    'Read the control reports, and decide in access reviews whether staff keep their access',
  INFOSEC_OFFICER: "Decide in access reviews on the control reviewers' own access",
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
