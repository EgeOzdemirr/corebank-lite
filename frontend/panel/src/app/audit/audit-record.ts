import { HttpResourceRequest } from '@angular/common/http';
import { PAGE_SIZE } from '../shared/list-page';

export const AUDIT_RECORDS_URL = '/audit/records';
export const AUDIT_VERIFY_URL = '/audit/verify';

/**
 * What the list can be filtered by: account and transfer events, staff's looks at both (ADR-0037) and at AML data
 * (ADR-0038), the reads of the trail itself (ADR-0021), logins, changes of rights and gaps in them (ADR-0035), and
 * requests refused with 401 or 403 (ADR-0036).
 */
export const EVENT_TYPES = [
  'AccountOpened',
  'AccountViewed',
  'TransferRequested',
  'TransferApproved',
  'TransferPosted',
  'TransferFailed',
  'TransferReversalRequested',
  'TransferReversalApproved',
  'TransferReversalRejected',
  'TransferReversed',
  'TransferViewed',
  'AmlViewed',
  'AuditRecordsRead',
  'AuditSubjectIndexBuilt',
  'AuditPayloadKeyDestroyed',
  'IdentityUserEvent',
  'IdentityAdministrationEvent',
  'IdentityEventsMissing',
  'AccessRefused',
] as const;
export type EventType = (typeof EVENT_TYPES)[number];

/** As audit-service's ReadReason: why somebody reads the records, stored with every read (ADR-0021). */
export const READ_REASONS = ['AUDIT_SAMPLING', 'INVESTIGATION', 'EVIDENCE_VERIFICATION'] as const;
export type ReadReason = (typeof READ_REASONS)[number];

/** The correlation ids the gateway and audit-service accept (ADR-0015, ADR-0021). */
const CORRELATION_ID_FORMAT = /^[A-Za-z0-9._:-]{1,64}$/;

/**
 * As audit-service's AuditRecordResponse: the envelope as stored, the record's place in the chain, and the message
 * with every IBAN and name masked by the service (ADR-0021). The panel never sees the unmasked message.
 */
export interface AuditRecord {
  readonly sequenceNumber: number;
  readonly eventId: string;
  readonly eventType: string;
  readonly schemaVersion: number;
  readonly topic: string;
  readonly occurredAt: string;
  readonly correlationId: string;
  readonly actorUserId: string;
  readonly recordedAt: string;
  readonly hashFormat: string;
  readonly recordHash: string;
  readonly messageReadable: boolean;
  readonly message: unknown;
}

export interface AuditRecordPage {
  readonly records: readonly AuditRecord[];
  readonly page: number;
  readonly size: number;
  readonly totalRecords: number;
  /** The highest sequence number of the list this page was cut from. */
  readonly upTo: number;
}

/** As ChainVerificationResponse: the break fields are null while the chain is valid. */
export interface ChainVerification {
  readonly status: 'VALID' | 'BROKEN';
  readonly verifiedRecords: number;
  readonly firstBrokenSequenceNumber: number | null;
  readonly breakReason: string | null;
}

export interface AuditFilter {
  readonly correlationId?: string;
  readonly eventType?: EventType;
}

/** The filter from the address bar; a value the service would refuse is left out instead of sent. */
export function auditFilterFrom(
  correlationId: string | undefined,
  eventType: string | undefined,
): AuditFilter {
  return {
    correlationId:
      correlationId !== undefined && CORRELATION_ID_FORMAT.test(correlationId)
        ? correlationId
        : undefined,
    eventType: EVENT_TYPES.find((type) => type === eventType),
  };
}

export function isCorrelationId(candidate: string): boolean {
  return CORRELATION_ID_FORMAT.test(candidate);
}

/**
 * One page of the list that ends with the record {@link upTo}, or of the whole trail as it is now. Every read adds a
 * record, so the pages after the first name the list they belong to.
 */
export function auditRecordPageRequest(
  page: number,
  filter: AuditFilter,
  reason: ReadReason,
  upTo: number | undefined,
): HttpResourceRequest {
  const params: Record<string, string | number> = { reason, page, size: PAGE_SIZE };
  if (upTo !== undefined) {
    params['upTo'] = upTo;
  }
  if (filter.correlationId !== undefined) {
    params['correlationId'] = filter.correlationId;
  }
  if (filter.eventType !== undefined) {
    params['eventType'] = filter.eventType;
  }
  return { url: AUDIT_RECORDS_URL, params };
}

/** The masked message as indented JSON, shown as text only. */
export function formatMessage(message: unknown): string {
  return JSON.stringify(message, null, 2);
}
