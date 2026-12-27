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
import { Router, RouterLink } from '@angular/router';
import { ActionResult } from '../shared/action-error';
import { ActionNotice } from '../shared/action-notice';
import { ConfirmButton } from '../shared/confirm-button';
import { describeLoadError } from '../shared/list-page';
import {
  Alert,
  ALERTS_URL,
  Dismissal,
  DISMISSAL_REASONS,
  REVEAL_REASONS,
  TransferParties,
} from './alert';
import { AlertFacts } from './alert-facts';
import { AmlCase, CASES_URL } from './aml-case';
import { StaffActions, AnsweredAction } from '../shared/staff-actions';
import { AmlStaff } from './aml-staff';
import { AML_VIEW_REASONS, AmlViews, asksForReason } from './aml-views';
import { PartyTable } from './party-table';
import { ReasonForm, ReasonFormValues } from '../shared/reason-form';
import { ViewReasonChoice } from '../shared/view-reason';
import { WHITELIST_REASONS, WHITELIST_URL, WhitelistEntry } from './whitelist-entry';

/**
 * One alert and what can be done about it (ADR-0032): an analyst dismisses it or opens a case; a sanctions alert is
 * never dismissed. Parties are opened only for an alert in a case, and the page forgets them when it is left.
 */
@Component({
  selector: 'panel-alert-page',
  imports: [
    ActionNotice,
    AlertFacts,
    ConfirmButton,
    DatePipe,
    PartyTable,
    ReasonForm,
    RouterLink,
    ViewReasonChoice,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Alert</h1>
    <p class="iban">{{ alertId() }}</p>
    <panel-action-notice [result]="lastResult()" />
    @if (asksForReason(alert.error())) {
      <panel-view-reason label="Show the alert" [reasons]="viewReasons" [(reason)]="views.reason" />
    } @else if (alert.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (alert.value(); as found) {
      <p>
        Status: {{ found.summary.status }}
        @if (found.summary.caseId; as caseId) {
          (<a [routerLink]="['/aml-cases', caseId]">case</a>)
        }
        · Account: <span class="iban">{{ found.summary.accountId }}</span> · Customer:
        @if (found.summary.customerId; as customerId) {
          <a class="iban" [routerLink]="['/aml-customers', customerId]">{{ customerId }}</a>
        } @else {
          not known yet
        }
      </p>
      @if (staff.isAnalyst() && found.summary.status === 'NEW') {
        <div class="decisions">
          <panel-confirm-button
            label="Open a case"
            question="Open a case about this customer with this alert?"
            [disabled]="busy()"
            (confirmed)="openCase()"
          />
          @if (canDismiss()) {
            <panel-reason-form
              label="Dismiss"
              [reasons]="dismissalReasons"
              [withNote]="true"
              [action]="dismiss"
            />
          }
        </div>
      }
      @if (staff.isAnalyst() && found.sanctionsMatch) {
        <div class="decisions">
          <panel-reason-form
            label="Propose for the whitelist"
            hint="A supervisor decides. Once approved, this account and listed entry raise no new alert."
            [reasons]="whitelistReasons"
            [withDays]="true"
            [withNote]="true"
            [action]="proposeWhitelistEntry"
          />
        </div>
      }
      <h2>What was detected</h2>
      <panel-alert-facts [alert]="found" />
      <h2>Transfers</h2>
      <panel-party-table
        [parties]="found.parties"
        [opened]="opened()"
        [open]="found.summary.caseId ? openParties : undefined"
      />
      @if (found.dismissal; as dismissal) {
        <h2>Dismissal</h2>
        <p>
          {{ dismissal.reasonCode }}, by {{ staff.label(dismissal.dismissedBy) }} on
          {{ dismissal.dismissedAt | date: 'yyyy-MM-dd HH:mm' }}
          @if (dismissal.verdict) {
            · {{ dismissal.verdict }} by {{ staff.label(dismissal.reviewedBy) }}
          }
        </p>
        @if (note(); as text) {
          <blockquote class="note">{{ text }}</blockquote>
        } @else {
          <panel-reason-form
            label="Open the note"
            hint="The opening is recorded with your id and the reason."
            [reasons]="revealReasons"
            [action]="openNote"
          />
        }
      }
    } @else {
      <p>Loading…</p>
    }
  `,
})
export class AlertPage {
  /** The route's parameter, bound by the router. */
  readonly alertId = input.required<string>();

  private readonly router = inject(Router);
  private readonly actions = inject(StaffActions);
  protected readonly staff = inject(AmlStaff);

  protected readonly views = inject(AmlViews);
  protected readonly viewReasons = AML_VIEW_REASONS;
  protected readonly asksForReason = asksForReason;
  protected readonly dismissalReasons = DISMISSAL_REASONS;
  protected readonly revealReasons = REVEAL_REASONS;
  protected readonly whitelistReasons = WHITELIST_REASONS;
  protected readonly loadError = describeLoadError;
  private readonly url = computed(() => `${ALERTS_URL}/${this.alertId()}`);
  protected readonly alert = httpResource<Alert>(() => this.views.one(this.url()));
  protected readonly busy = signal(false);
  // Another alert in the same page starts with nothing opened.
  protected readonly lastResult = linkedSignal<string, ActionResult | undefined>({
    source: this.alertId,
    computation: () => undefined,
  });
  protected readonly opened = linkedSignal<string, Readonly<Record<string, TransferParties>>>({
    source: this.alertId,
    computation: () => ({}),
  });
  protected readonly note = linkedSignal<string, string | undefined>({
    source: this.alertId,
    computation: () => undefined,
  });
  /** Never a sanctions alert, and never a second time once a dismissal was overturned. */
  protected readonly canDismiss = computed(() => {
    const found = this.alert.hasValue() ? this.alert.value() : undefined;
    return found !== undefined && found.sanctionsMatch === null && found.dismissal === null;
  });

  protected async openCase(): Promise<void> {
    this.busy.set(true);
    try {
      const result = await this.actions.send<AmlCase>(
        CASES_URL,
        { alertId: this.alertId() },
        'Case opened.',
      );
      if (result.answer) {
        await this.router.navigate(['/aml-cases', result.answer.caseId]);
      } else {
        this.settle(result);
      }
    } finally {
      this.busy.set(false);
    }
  }

  protected readonly dismiss = async ({ reason, note }: ReasonFormValues): Promise<boolean> =>
    this.settle(
      await this.actions.send<Dismissal>(
        `${this.url()}/dismissal`,
        { reasonCode: reason, note },
        'Alert dismissed.',
      ),
    );

  protected readonly proposeWhitelistEntry = async (values: ReasonFormValues): Promise<boolean> =>
    this.settle(
      await this.actions.send<WhitelistEntry>(
        WHITELIST_URL,
        {
          alertId: this.alertId(),
          reasonCode: values.reason,
          note: values.note,
          validityDays: values.days,
        },
        'Proposed. The entry applies once a supervisor has approved it.',
      ),
    );

  protected readonly openParties = async (transferId: string, reason: string): Promise<boolean> => {
    const alertId = this.alertId();
    const caseUrl = `${CASES_URL}/${this.alert.value()?.summary.caseId}`;
    const result = await this.actions.send<TransferParties>(
      `${caseUrl}/party-reveals`,
      { transferId, reasonCode: reason },
      'Parties opened; the opening is on record.',
    );
    const answer = result.answer;
    if (answer && alertId === this.alertId()) {
      this.opened.update((earlier) => ({ ...earlier, [transferId]: answer }));
    }
    this.lastResult.set(result);
    return result.done;
  };

  protected readonly openNote = async ({ reason }: ReasonFormValues): Promise<boolean> => {
    const alertId = this.alertId();
    const result = await this.actions.send<{ readonly note: string }>(
      `${this.url()}/dismissal-note-reveals`,
      { reasonCode: reason },
      'Note opened; the opening is on record.',
    );
    if (alertId === this.alertId()) {
      this.note.set(result.answer?.note);
      this.lastResult.set(result);
    }
    return result.done;
  };

  private settle(result: AnsweredAction<unknown>): boolean {
    this.lastResult.set(result);
    this.alert.reload();
    return result.done;
  }
}
