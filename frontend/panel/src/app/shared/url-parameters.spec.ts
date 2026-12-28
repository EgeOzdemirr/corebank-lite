import { HttpResourceRequest } from '@angular/common/http';
import { accountPageRequest } from '../accounts/account';
import { ALERTS_URL } from '../aml/alert';
import { AmlViews } from '../aml/aml-views';
import { auditFilterFrom, auditRecordPageRequest } from '../audit/audit-record';
import { reversalPageRequest } from '../reversals/reversal';
import { transferPageRequest } from '../transfers/transfer';

/**
 * The only query parameters the panel sends, and the only ones the services' rule allows (ADR-0019): paging, a status,
 * a correlation id, an event type, a subject's type and id, a reason code and a sequence number. Paths and query
 * strings reach access logs and browser history, so a filter by name, IBAN or TCKN never becomes a query parameter.
 */
const ALLOWED_QUERY_PARAMETERS = [
  'page',
  'size',
  'status',
  'correlationId',
  'eventType',
  'subjectType',
  'subjectId',
  'reason',
  'upTo',
];

function queryParameterNames(request: HttpResourceRequest): string[] {
  return Object.keys((request.params ?? {}) as Record<string, unknown>);
}

function alertRequest(): HttpResourceRequest {
  const views = new AmlViews();
  views.reason.set('CASEWORK');
  return views.list(ALERTS_URL, 3, 'NEW') ?? { url: ALERTS_URL };
}

describe('query parameters sent to the services', () => {
  it.each<[string, HttpResourceRequest]>([
    ['accounts', accountPageRequest(3, 'CUSTOMER_REQUEST')],
    ['transfers', transferPageRequest(3, 'POSTED', 'COMPLAINT')],
    ['reversals', reversalPageRequest(3, 'APPROVED', 'COMPLAINT')],
    ['alerts', alertRequest()],
    [
      'audit records',
      auditRecordPageRequest(
        3,
        {
          correlationId: 'corr-1',
          eventType: 'TransferPosted',
          subject: { type: 'CASE', id: '5d0c8f1a-0000-4000-8000-0000000000ca' },
        },
        'AUDIT_SAMPLING',
        42,
      ),
    ],
  ])('the %s list sends only allowed parameters', (_list, request) => {
    expect(queryParameterNames(request).length).toBeGreaterThan(0);
    expect(ALLOWED_QUERY_PARAMETERS).toEqual(expect.arrayContaining(queryParameterNames(request)));
  });

  it.each(['ayse.sentetik@example.com', 'Ayşe Sentetik', 'TR12 9999 9000 0000 0000 0000 01'])(
    'a filter typed as %j is not sent',
    (typed) => {
      const filter = auditFilterFrom({
        correlationId: typed,
        subjectType: 'CUSTOMER',
        subjectId: typed,
      });

      expect(filter.correlationId).toBeUndefined();
      expect(filter.subject).toBeUndefined();
      const request = auditRecordPageRequest(0, filter, 'AUDIT_SAMPLING', undefined);
      expect(queryParameterNames(request)).toEqual(['reason', 'page', 'size']);
    },
  );
});
