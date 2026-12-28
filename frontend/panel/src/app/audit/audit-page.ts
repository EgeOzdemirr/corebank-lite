import { DatePipe } from '@angular/common';
import { HttpClient, httpResource } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { choiceFrom } from '../shared/choice';
import { describeLoadError, pageNumberFrom, restartListWith } from '../shared/list-page';
import { Pager } from '../shared/pager';
import { ReasonForm, ReasonFormValues } from '../shared/reason-form';
import {
  AUDIT_VERIFY_URL,
  AuditFilter,
  auditFilterFrom,
  AuditRecordPage,
  auditRecordPageRequest,
  auditSubjectFrom,
  ChainVerification,
  describeAuditLoadError,
  EVENT_TYPES,
  formatMessage,
  isCorrelationId,
  READ_REASONS,
  ReadReason,
  SUBJECT_TYPES,
  TypedAuditFilter,
} from './audit-record';

/** Characters of the record hash shown in the list; the full hash is in the title. */
const SHORT_HASH_LENGTH = 12;

/**
 * The audit trail for auditors (ADR-0011, ADR-0021): newest first, filtered by correlation id, event type or what the
 * records are about (ADR-0039), each message as audit-service masks it. Nothing is listed before a reason is chosen, once per visit to the page: every page
 * of the list is a record of the trail itself, with the reader and the reason. The panel keeps nothing.
 */
@Component({
  selector: 'panel-audit-page',
  imports: [DatePipe, Pager, ReasonForm, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Audit trail</h1>
    <section class="chain">
      <button type="button" [disabled]="verifying()" (click)="verifyChain()">
        Verify the chain
      </button>
      @if (verifying()) {
        <span>Verifying…</span>
      } @else if (verification(); as result) {
        @if (result.status === 'VALID') {
          <span role="status" class="valid"
            >VALID; records checked: {{ result.verifiedRecords }}.</span
          >
        } @else {
          <span role="alert" class="broken">
            BROKEN at record {{ result.firstBrokenSequenceNumber }} ({{ result.breakReason }});
            records that hold before it: {{ result.verifiedRecords }}.
          </span>
        }
      } @else if (verificationError(); as error) {
        <span role="alert">{{ error }}</span>
      }
    </section>

    <form
      class="filters"
      (submit)="
        $event.preventDefault();
        showFilter({
          correlationId: correlationInput.value.trim(),
          eventType: typeSelect.value,
          subjectType: subjectTypeSelect.value,
          subjectId: subjectInput.value.trim(),
        })
      "
    >
      <label>
        Correlation id
        <input #correlationInput [value]="filter().correlationId ?? ''" maxlength="64" />
      </label>
      <label>
        Event type
        <select #typeSelect>
          <option value="" [selected]="filter().eventType === undefined">Every type</option>
          @for (type of eventTypes; track type) {
            <option [value]="type" [selected]="type === filter().eventType">{{ type }}</option>
          }
        </select>
      </label>
      <label>
        About
        <select #subjectTypeSelect name="subjectType">
          <option value="" [selected]="filter().subject === undefined">Anything</option>
          @for (type of subjectTypes; track type) {
            <option [value]="type" [selected]="type === filter().subject?.type">{{ type }}</option>
          }
        </select>
      </label>
      <label>
        Its id
        <input
          #subjectInput
          name="subjectId"
          [value]="filter().subject?.id ?? ''"
          maxlength="36"
          size="36"
        />
      </label>
      <button type="submit">Filter</button>
      <a routerLink="." [queryParams]="{}">Clear</a>
      @if (filterError(); as error) {
        <span role="alert">{{ error }}</span>
      }
    </form>

    @if (reason(); as chosen) {
      <p class="reason">Read for {{ chosen }}; every page is recorded with your id.</p>
    }
    @if (reason() === undefined) {
      <panel-reason-form
        label="List the records"
        hint="Every page you open is recorded in the audit trail with your id and the reason."
        [reasons]="readReasons"
        [action]="startReading"
      />
    } @else if (records.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (records.value(); as list) {
      @if (list.unindexedRecords) {
        <p role="status">
          What {{ list.unindexedRecords }} records are about is not fully known, so this search may
          have missed them.
        </p>
      }
      @if (list.records.length === 0) {
        <p>No audit records on this page.</p>
      } @else {
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">#</th>
                <th scope="col">Occurred</th>
                <th scope="col">Event</th>
                <th scope="col">Correlation id</th>
                <th scope="col">Actor</th>
                <th scope="col">Hash</th>
                <th scope="col">Message</th>
              </tr>
            </thead>
            <tbody>
              @for (record of list.records; track record.sequenceNumber) {
                <tr>
                  <td>{{ record.sequenceNumber }}</td>
                  <td>{{ record.occurredAt | date: 'yyyy-MM-dd HH:mm:ss' }}</td>
                  <td>{{ record.eventType }} v{{ record.schemaVersion }}</td>
                  <td>
                    <a
                      routerLink="."
                      [queryParams]="{
                        correlationId: record.correlationId,
                        eventType: null,
                        subjectType: null,
                        subjectId: null,
                        page: null,
                      }"
                    >
                      {{ record.correlationId }}
                    </a>
                  </td>
                  <td>{{ record.actorUserId }}</td>
                  <td class="iban" [title]="record.hashFormat + ':' + record.recordHash">
                    {{ record.recordHash.slice(0, shortHash) }}…
                  </td>
                  <td>
                    @if (record.messageReadable) {
                      <button type="button" (click)="toggle(record.sequenceNumber)">
                        {{ opened() === record.sequenceNumber ? 'Hide' : 'Show' }}
                      </button>
                    } @else {
                      <span class="reason">Not readable</span>
                    }
                  </td>
                </tr>
                @if (opened() === record.sequenceNumber) {
                  <tr class="message">
                    <td colspan="7">
                      <pre>{{ formatMessage(record.message) }}</pre>
                    </td>
                  </tr>
                }
              }
            </tbody>
          </table>
        </div>
      }
      <panel-pager [page]="list.page" [size]="list.size" [total]="list.totalRecords" />
    } @else {
      <p>Loading…</p>
    }
  `,
})
export class AuditPage {
  /** The query parameters, bound by the router. */
  readonly page = input<string>();
  readonly correlationId = input<string>();
  readonly eventType = input<string>();
  readonly subjectType = input<string>();
  readonly subjectId = input<string>();

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly http = inject(HttpClient);

  protected readonly eventTypes = EVENT_TYPES;
  protected readonly subjectTypes = SUBJECT_TYPES;
  protected readonly shortHash = SHORT_HASH_LENGTH;
  protected readonly formatMessage = formatMessage;
  protected readonly loadError = describeAuditLoadError;
  protected readonly filter = computed(() =>
    auditFilterFrom({
      correlationId: this.correlationId(),
      eventType: this.eventType(),
      subjectType: this.subjectType(),
      subjectId: this.subjectId(),
    }),
  );
  private readonly pageNumber = computed(() => pageNumberFrom(this.page()));
  protected readonly readReasons = READ_REASONS;
  protected readonly reason = signal<ReadReason | undefined>(undefined);
  /** The list the later pages are cut from: what the last first page answered, for the filter it was asked with. */
  private readonly list = signal<{ filter: AuditFilter; upTo: number } | undefined>(undefined);
  protected readonly records = httpResource<AuditRecordPage>(() => {
    const reason = this.reason();
    return reason === undefined
      ? undefined
      : auditRecordPageRequest(this.pageNumber(), this.filter(), reason, this.upToOfList());
  });
  protected readonly opened = signal<number | undefined>(undefined);
  protected readonly filterError = signal<string | undefined>(undefined);
  protected readonly verifying = signal(false);
  protected readonly verification = signal<ChainVerification | undefined>(undefined);
  protected readonly verificationError = signal<string | undefined>(undefined);

  protected readonly startReading = ({ reason }: ReasonFormValues): Promise<boolean> => {
    this.reason.set(choiceFrom(READ_REASONS, reason));
    return Promise.resolve(this.reason() !== undefined);
  };

  constructor() {
    effect(() => {
      if (this.records.hasValue()) {
        this.list.set({ filter: untracked(this.filter), upTo: this.records.value().upTo });
      }
    });
  }

  /** Nothing on the first page, which starts a new list. Untracked: an answer must not ask for its page again. */
  private upToOfList(): number | undefined {
    const list = untracked(this.list);
    return this.pageNumber() > 0 && list?.filter === this.filter() ? list.upTo : undefined;
  }

  protected toggle(sequenceNumber: number): void {
    this.opened.update((current) => (current === sequenceNumber ? undefined : sequenceNumber));
  }

  protected showFilter(typed: TypedAuditFilter): Promise<boolean> | undefined {
    this.filterError.set(mistakeIn(typed));
    if (this.filterError() !== undefined) {
      return undefined;
    }
    const chosen = auditFilterFrom(typed);
    return restartListWith(this.router, this.route, {
      correlationId: chosen.correlationId ?? null,
      eventType: chosen.eventType ?? null,
      subjectType: chosen.subject?.type ?? null,
      subjectId: chosen.subject?.id ?? null,
    });
  }

  /** Reads the whole chain, so only on request (ADR-0011). */
  protected async verifyChain(): Promise<void> {
    this.verifying.set(true);
    this.verification.set(undefined);
    this.verificationError.set(undefined);
    try {
      this.verification.set(
        await firstValueFrom(this.http.get<ChainVerification>(AUDIT_VERIFY_URL)),
      );
    } catch (error: unknown) {
      this.verificationError.set(describeLoadError(error));
    } finally {
      this.verifying.set(false);
    }
  }
}

/** What has to be put right before the list can be filtered; left out quietly, it would look like a filter that holds. */
function mistakeIn(typed: TypedAuditFilter): string | undefined {
  if (typed.correlationId && !isCorrelationId(typed.correlationId)) {
    return "A correlation id has 1 to 64 letters, digits, '.', '_', ':' or '-'.";
  }
  const namesSubject = Boolean(typed.subjectType) || Boolean(typed.subjectId);
  return namesSubject && auditSubjectFrom(typed.subjectType, typed.subjectId) === undefined
    ? 'Choose what the records are about, and give its full id (a UUID).'
    : undefined;
}
