import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { ActionResult } from '../shared/action-error';
import { ActionNotice } from '../shared/action-notice';
import { ConfirmButton } from '../shared/confirm-button';
import { describeLoadError } from '../shared/list-page';
import { shortId } from '../shared/short-id';
import { AlertSummary, REVEAL_REASONS } from './alert';
import { AlertTable } from './alert-table';
import { StaffActions } from '../shared/staff-actions';
import {
  AmlCase,
  CaseFile,
  CaseNotes,
  CASES_URL,
  CLOSURE_REASONS,
  ClosureReason,
  RETURN_REASONS,
} from './aml-case';
import { AmlPage } from './aml-page';
import { AmlStaff } from './aml-staff';
import { AML_VIEW_REASONS, AmlViews, asksForReason } from './aml-views';
import { ReasonForm, ReasonFormValues } from '../shared/reason-form';
import { ViewReasonChoice } from '../shared/view-reason';
import { ReportDraftView } from './report-draft';

/**
 * One case (ADR-0032): its record, what the assigned analyst does with it, and the supervisor's decision on its
 * closure. The customer's undecided alerts are listed first, because no closure is approved while there is one.
 */
@Component({
  selector: 'panel-case-page',
  imports: [
    ActionNotice,
    AlertTable,
    ConfirmButton,
    DatePipe,
    ReasonForm,
    ReportDraftView,
    RouterLink,
    ViewReasonChoice,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Case</h1>
    <p class="iban">{{ caseId() }}</p>
    <panel-action-notice [result]="lastResult()" />
    @if (asksForReason(file.error())) {
      <panel-view-reason label="Show the case" [reasons]="viewReasons" [(reason)]="views.reason" />
    } @else if (file.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (file.value(); as found) {
      @let summary = found.summary;
      <dl class="facts">
        <dt>Status</dt>
        <dd>{{ summary.status }} (version {{ summary.version }})</dd>
        <dt>Customer</dt>
        <dd class="iban">
          @if (summary.customerId; as customerId) {
            <a [routerLink]="['/aml-customers', customerId]">{{ customerId }}</a>
          } @else {
            not known yet; the case takes alerts on account {{ summary.accountId }} only
          }
        </dd>
        <dt>Assigned to</dt>
        <dd>{{ staff.label(summary.assignedTo) }}</dd>
        @if (summary.closure; as closure) {
          <dt>Proposed closure</dt>
          <dd>
            {{ closure.outcome }}: {{ closure.reasonCode }}, by
            {{ staff.label(closure.proposedBy) }} on
            {{ closure.proposedAt | date: 'yyyy-MM-dd HH:mm' }}
          </dd>
          @if (closure.closedBy) {
            <dt>Approved</dt>
            <dd>
              by {{ staff.label(closure.closedBy) }} on
              {{ closure.closedAt | date: 'yyyy-MM-dd HH:mm' }}
            </dd>
          }
        }
      </dl>

      @if (summary.status !== 'CLOSED') {
        <h2>Undecided alerts of this customer</h2>
        @if (undecided.error(); as error) {
          <p role="alert">{{ loadError(error) }}</p>
        } @else if (undecided.value(); as waiting) {
          @if (waiting.totalItems === 0) {
            <p>None.</p>
          } @else {
            <p class="notice failed">
              {{ waiting.totalItems }} undecided. The closure cannot be approved until each is in a
              case or dismissed.
              @if (waiting.totalItems > waiting.items.length) {
                The first {{ waiting.items.length }} are shown.
              }
            </p>
            <panel-alert-table
              [alerts]="waiting.items"
              [actionLabel]="canAdd() ? 'Add to this case' : undefined"
              [disabled]="busy()"
              (chosen)="addAlert($event)"
            />
          }
        } @else {
          <p>Loading…</p>
        }
      }

      <div class="decisions">
        @if (canAdd()) {
          @if (!isMine()) {
            <panel-confirm-button
              label="Take the case"
              [question]="
                summary.assignedTo ? 'Take the case over from a colleague?' : 'Take the case on?'
              "
              [disabled]="busy()"
              (confirmed)="take()"
            />
          }
          <panel-reason-form label="Add a note" [withNote]="true" [action]="addNote" />
        }
        @if (canPropose()) {
          <panel-reason-form
            label="Propose closure"
            [reasons]="closureReasons"
            [outcomes]="closureOutcomes"
            [withNote]="true"
            [action]="propose"
          />
        }
        @if (canDecide()) {
          <panel-confirm-button
            label="Approve closure"
            [question]="'Close the case as ' + summary.closure?.outcome + '?'"
            [disabled]="busy() || !nothingUndecided()"
            (confirmed)="approve(summary)"
          />
          <panel-reason-form
            label="Send back"
            [reasons]="returnReasons"
            [withNote]="true"
            [action]="sendBack"
          />
        }
      </div>

      <h2>Record</h2>
      @if (canOpenNotes() && !notes()) {
        <panel-reason-form
          label="Open the notes"
          hint="The opening is recorded with your id and the reason."
          [reasons]="revealReasons"
          [action]="openNotes"
        />
      }
      <div class="table-scroll">
        <table>
          <thead>
            <tr>
              <th scope="col">#</th>
              <th scope="col">When</th>
              <th scope="col">Step</th>
              <th scope="col">By</th>
              <th scope="col">Reason</th>
              <th scope="col">Alerts</th>
            </tr>
          </thead>
          <tbody>
            @for (step of found.steps; track step.number) {
              <tr>
                <td>{{ step.number }}</td>
                <td>{{ step.at | date: 'yyyy-MM-dd HH:mm' }}</td>
                <td>{{ step.action }}</td>
                <td>{{ staff.label(step.actor) }}</td>
                <td>{{ step.reasonCode ?? '-' }}</td>
                <td class="iban">
                  @for (alertId of step.alertIds; track alertId) {
                    <a [routerLink]="['/aml-alerts', alertId]" [title]="alertId">{{
                      shortId(alertId)
                    }}</a>&ngsp;
                  }
                </td>
              </tr>
              @if (notes()?.[step.number]; as note) {
                <tr class="message">
                  <td colspan="6">
                    <blockquote class="note">{{ note }}</blockquote>
                  </td>
                </tr>
              }
            }
          </tbody>
        </table>
      </div>

      @if (summary.status === 'CLOSED') {
        <h2>Evidence</h2>
        <p>
          The record, the alerts and the rule versions as they were at the closure. The notes and
          the parties are in it encrypted, each under a key of its own that is destroyed when its
          retention period ends. The audit trail holds the digest that proves a copy unchanged.
        </p>
        <button type="button" [disabled]="busy()" (click)="downloadEvidence()">
          Download the evidence pack
        </button>
      }

      @if (summary.closure?.outcome === 'STR_DRAFTED') {
        <h2>Report draft</h2>
        @if (draftShown()) {
          <panel-report-draft [caseId]="caseId()" />
        } @else {
          <button type="button" (click)="draftShown.set(true)">Show the draft</button>
        }
      }
    } @else {
      <p>Loading…</p>
    }
  `,
})
export class CasePage {
  /** The route's parameter, bound by the router. */
  readonly caseId = input.required<string>();

  private readonly actions = inject(StaffActions);
  protected readonly staff = inject(AmlStaff);

  protected readonly views = inject(AmlViews);
  protected readonly viewReasons = AML_VIEW_REASONS;
  protected readonly asksForReason = asksForReason;
  protected readonly closureReasons = Object.keys(CLOSURE_REASONS);
  protected readonly closureOutcomes = CLOSURE_REASONS;
  protected readonly returnReasons = RETURN_REASONS;
  protected readonly revealReasons = REVEAL_REASONS;
  protected readonly shortId = shortId;
  protected readonly loadError = describeLoadError;

  private readonly url = computed(() => `${CASES_URL}/${this.caseId()}`);
  protected readonly file = httpResource<CaseFile>(() => this.views.one(this.url()));
  private readonly shown = computed(() => this.file.hasValue());
  protected readonly undecided = httpResource<AmlPage<AlertSummary>>(() =>
    this.shown() ? this.views.one(`${this.url()}/undecided-alerts`) : undefined,
  );
  private readonly summary = computed(() =>
    this.file.hasValue() ? this.file.value().summary : undefined,
  );

  protected readonly busy = signal(false);
  // Another case in the same page starts with nothing opened.
  protected readonly lastResult = linkedSignal<string, ActionResult | undefined>({
    source: this.caseId,
    computation: () => undefined,
  });
  protected readonly notes = linkedSignal<string, Readonly<Record<number, string>> | undefined>({
    source: this.caseId,
    computation: () => undefined,
  });
  protected readonly draftShown = linkedSignal<string, boolean>({
    source: this.caseId,
    computation: () => false,
  });

  protected readonly isMine = computed(() => this.staff.isMe(this.summary()?.assignedTo ?? null));
  protected readonly canAdd = computed(
    () => this.staff.isAnalyst() && ['OPEN', 'UNDER_REVIEW'].includes(this.summary()?.status ?? ''),
  );
  protected readonly canPropose = computed(
    () => this.canAdd() && this.isMine() && this.summary()?.status === 'UNDER_REVIEW',
  );
  protected readonly canDecide = computed(
    () => this.staff.isSupervisor() && this.summary()?.status === 'PENDING_CLOSURE',
  );
  protected readonly canOpenNotes = computed(() => this.staff.isSupervisor() || this.isMine());
  /** Known to be none; while the list loads or has failed, the approval waits too. */
  protected readonly nothingUndecided = computed(
    () => this.undecided.hasValue() && this.undecided.value().totalItems === 0,
  );

  protected take(): Promise<boolean> {
    return this.act('/assignment', null, 'The case is yours.');
  }

  protected addAlert(alert: AlertSummary): Promise<boolean> {
    return this.act('/alerts', { alertId: alert.alertId }, 'Alert added to the case.');
  }

  protected approve(reviewed: AmlCase): Promise<boolean> {
    return this.act('/closure-approval', { version: reviewed.version }, 'Case closed.');
  }

  protected readonly addNote = ({ note }: ReasonFormValues): Promise<boolean> =>
    this.act('/notes', { note }, 'Note added.');

  protected readonly propose = ({ reason, note }: ReasonFormValues): Promise<boolean> =>
    this.act(
      '/closure-proposal',
      { outcome: CLOSURE_REASONS[reason as ClosureReason], reasonCode: reason, note },
      'Closure proposed. It waits for a supervisor who has not worked on the case.',
    );

  protected readonly sendBack = ({ reason, note }: ReasonFormValues): Promise<boolean> =>
    this.act(
      '/closure-return',
      { version: this.summary()?.version, reasonCode: reason, note },
      'Sent back to the analyst.',
    );

  protected readonly openNotes = async ({ reason }: ReasonFormValues): Promise<boolean> => {
    const caseId = this.caseId();
    const result = await this.actions.send<CaseNotes>(
      `${this.url()}/note-reveals`,
      { reasonCode: reason },
      'Notes opened; the opening is on record.',
    );
    if (caseId === this.caseId()) {
      this.lastResult.set(result);
      this.notes.set(
        result.answer &&
          Object.fromEntries(result.answer.notes.map(({ step, note }) => [step, note])),
      );
    }
    return result.done;
  };

  protected async downloadEvidence(): Promise<void> {
    const caseId = this.caseId();
    this.busy.set(true);
    try {
      const result = await this.actions.save(
        `${this.url()}/evidence-pack`,
        `case-${caseId}.zip`,
        this.views.params(),
      );
      if (caseId === this.caseId()) {
        this.lastResult.set(result);
      }
    } finally {
      this.busy.set(false);
    }
  }

  /** Whatever the answer, the case may have changed: both lists are read again. */
  private async act(path: string, body: object | null, done: string): Promise<boolean> {
    this.busy.set(true);
    try {
      const result = await this.actions.send<AmlCase>(`${this.url()}${path}`, body, done);
      this.lastResult.set(result);
      this.file.reload();
      this.undecided.reload();
      return result.done;
    } finally {
      this.busy.set(false);
    }
  }
}
