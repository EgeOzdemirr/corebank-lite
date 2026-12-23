import { Alert, AlertSummary, TransferParties } from '../alert';
import { AmlCase, CaseFile } from '../aml-case';
import { AmlPage } from '../aml-page';

export const ALERT_ID = 'a1111111-0000-4000-8000-000000000001';
export const CASE_ID = 'c1111111-0000-4000-8000-000000000001';
export const CUSTOMER_ID = 'd1111111-0000-4000-8000-000000000001';
export const TRANSFER_ID = 'e1111111-0000-4000-8000-000000000001';
export const NOTE = 'The payments match the invoices of the last two months.';

export function pageOf<T>(...items: T[]): AmlPage<T> {
  return { items, page: 0, size: 20, totalItems: items.length };
}

export function alertSummary(changes: Partial<AlertSummary> = {}): AlertSummary {
  return {
    alertId: ALERT_ID,
    status: 'NEW',
    ruleId: 'R01',
    ruleVersion: 1,
    accountId: 'b1111111-0000-4000-8000-000000000001',
    customerId: CUSTOMER_ID,
    score: '1.00',
    transferCount: 3,
    totalAmount: { amount: '28500.00', currency: 'TRY' },
    detectedAt: '2026-12-22T09:30:00Z',
    caseId: null,
    ...changes,
  };
}

export const MASKED: TransferParties = {
  transferId: TRANSFER_ID,
  state: 'KEPT',
  sourceIban: 'TR** **** 0001',
  targetIban: 'TR** **** 0002',
  beneficiaryName: 'A*** S***',
};

export function alert(changes: Partial<Alert> = {}): Alert {
  return {
    summary: alertSummary(),
    parameterDigest: 'ab12',
    windowFrom: '2026-12-22T01:00:00Z',
    windowUntil: '2026-12-22T09:00:00Z',
    thresholdAmount: { amount: '10000.00', currency: 'TRY' },
    triggeringEventIds: ['f1111111-0000-4000-8000-000000000001'],
    transferIds: [TRANSFER_ID],
    parties: [MASKED],
    sanctionsMatch: null,
    dismissal: null,
    ...changes,
  };
}

export function amlCase(changes: Partial<AmlCase> = {}): AmlCase {
  return {
    caseId: CASE_ID,
    accountId: 'b1111111-0000-4000-8000-000000000001',
    customerId: CUSTOMER_ID,
    status: 'UNDER_REVIEW',
    version: 2,
    openedBy: 'analyst-subject',
    openedAt: '2026-12-22T10:00:00Z',
    assignedTo: 'own-subject',
    closure: null,
    ...changes,
  };
}

export function pendingCase(outcome = 'FALSE_POSITIVE'): AmlCase {
  return amlCase({
    status: 'PENDING_CLOSURE',
    version: 3,
    assignedTo: 'analyst-subject',
    closure: {
      outcome,
      reasonCode: 'EXPECTED_ACTIVITY',
      proposedBy: 'analyst-subject',
      proposedAt: '2026-12-22T11:00:00Z',
      closedBy: null,
      closedAt: null,
    },
  });
}

export function caseFile(summary: AmlCase): CaseFile {
  return {
    summary,
    steps: [
      {
        number: 1,
        action: 'OPENED',
        actor: 'analyst-subject',
        at: '2026-12-22T10:00:00Z',
        alertIds: [ALERT_ID],
        reasonCode: null,
      },
      {
        number: 2,
        action: 'NOTE_ADDED',
        actor: 'analyst-subject',
        at: '2026-12-22T10:05:00Z',
        alertIds: [],
        reasonCode: null,
      },
    ],
  };
}
