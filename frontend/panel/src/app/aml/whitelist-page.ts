import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { choiceFrom } from '../shared/choice';
import { ActionResult } from '../shared/action-error';
import { ActionNotice } from '../shared/action-notice';
import { ConfirmButton } from '../shared/confirm-button';
import { describeLoadError, pageNumberFrom, restartListWith } from '../shared/list-page';
import { Pager } from '../shared/pager';
import { shortId } from '../shared/short-id';
import { REVEAL_REASONS } from './alert';
import { StaffActions } from '../shared/staff-actions';
import { AmlStaff } from './aml-staff';
import { AML_VIEW_REASONS, AmlViews } from './aml-views';
import { ReasonForm, ReasonFormValues } from '../shared/reason-form';
import { ViewReasonChoice } from '../shared/view-reason';
import {
  WHITELIST_STATUSES,
  WHITELIST_URL,
  WhitelistEntry,
  WhitelistPageOfEntries,
} from './whitelist-entry';

type Decision = 'approval' | 'rejection' | 'revocation';

const DONE: Readonly<Record<Decision, string>> = {
  approval: 'Approved. This account and listed entry raise no new alert while the entry applies.',
  rejection: 'Rejected.',
  revocation: 'Revoked. The match raises alerts again.',
};

/** The sanctions whitelist (ADR-0031): what analysts proposed from an alert, and a supervisor's decision on it. */
@Component({
  selector: 'panel-whitelist-page',
  imports: [ActionNotice, ConfirmButton, DatePipe, Pager, ReasonForm, RouterLink, ViewReasonChoice],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Sanctions whitelist</h1>
    <panel-view-reason label="List the entries" [reasons]="viewReasons" [(reason)]="views.reason" />
    <label>
      Status
      <select #statusSelect (change)="showStatus(statusSelect.value)">
        @for (choice of statuses; track choice) {
          <option [value]="choice" [selected]="choice === statusFilter()">{{ choice }}</option>
        }
      </select>
    </label>
    <panel-action-notice [result]="lastResult()" />
    @if (entries.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (entries.value(); as list) {
      @if (list.entries.length === 0) {
        <p>No whitelist entries on this page.</p>
      } @else {
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">Proposed</th>
                <th scope="col">Account</th>
                <th scope="col">Listed entry</th>
                <th scope="col">Alert</th>
                <th scope="col">Reason</th>
                <th scope="col">Valid for</th>
                <th scope="col">Proposed by</th>
                <th scope="col">Decided by</th>
                <th scope="col">Note</th>
                @if (staff.isSupervisor()) {
                  <th scope="col">Decision</th>
                }
              </tr>
            </thead>
            <tbody>
              @for (entry of list.entries; track entry.whitelistEntryId) {
                <tr>
                  <td>{{ entry.proposedAt | date: 'yyyy-MM-dd HH:mm' }}</td>
                  <td class="iban" [title]="entry.accountId">{{ shortId(entry.accountId) }}</td>
                  <td>{{ entry.listSource }} {{ entry.listEntryId }}</td>
                  <td class="iban">
                    <a [routerLink]="['/aml-alerts', entry.alertId]" [title]="entry.alertId">{{
                      shortId(entry.alertId)
                    }}</a>
                  </td>
                  <td>{{ entry.reasonCode }}</td>
                  <td>
                    {{ entry.validityDays }} days
                    @if (entry.endsAt) {
                      (until {{ entry.endsAt | date: 'yyyy-MM-dd' }})
                    }
                  </td>
                  <td>{{ staff.label(entry.proposedBy) }}</td>
                  <td>{{ staff.label(entry.revokedBy ?? entry.decidedBy) }}</td>
                  <td>
                    @if (notes()[entry.whitelistEntryId]; as note) {
                      <blockquote class="note">{{ note }}</blockquote>
                    } @else {
                      <panel-reason-form
                        label="Open"
                        hint="The opening is recorded with your id and the reason."
                        [reasons]="revealReasons"
                        [action]="noteOpening(entry)"
                      />
                    }
                  </td>
                  @if (staff.isSupervisor()) {
                    <td class="actions">
                      @if (entry.status === 'PROPOSED') {
                        <panel-confirm-button
                          label="Approve"
                          question="Raise no alert on this match while the entry applies?"
                          [disabled]="busy()"
                          (confirmed)="decide(entry, 'approval')"
                        />
                        <panel-confirm-button
                          label="Reject"
                          question="Reject this entry?"
                          [disabled]="busy()"
                          (confirmed)="decide(entry, 'rejection')"
                        />
                      } @else if (entry.status === 'APPROVED') {
                        <panel-confirm-button
                          label="Revoke"
                          question="End this entry now?"
                          [disabled]="busy()"
                          (confirmed)="decide(entry, 'revocation')"
                        />
                      }
                    </td>
                  }
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
      <panel-pager [page]="list.page" [size]="list.size" [total]="list.totalEntries" />
    } @else if (views.reason()) {
      <p>Loading…</p>
    }
  `,
})
export class WhitelistPage {
  /** The query parameters, bound by the router. */
  readonly page = input<string>();
  readonly status = input<string>();

  protected readonly views = inject(AmlViews);
  protected readonly viewReasons = AML_VIEW_REASONS;
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly actions = inject(StaffActions);
  protected readonly staff = inject(AmlStaff);

  protected readonly statuses = WHITELIST_STATUSES;
  protected readonly revealReasons = REVEAL_REASONS;
  protected readonly shortId = shortId;
  protected readonly loadError = describeLoadError;
  protected readonly statusFilter = computed(
    () => choiceFrom(WHITELIST_STATUSES, this.status()) ?? 'PROPOSED',
  );
  protected readonly entries = httpResource<WhitelistPageOfEntries>(() =>
    this.views.list(WHITELIST_URL, pageNumberFrom(this.page()), this.statusFilter()),
  );
  protected readonly busy = signal(false);
  protected readonly lastResult = signal<ActionResult | undefined>(undefined);
  /** The notes opened on this page, by entry. */
  protected readonly notes = signal<Readonly<Record<string, string>>>({});

  constructor() {
    this.views.startVisit();
  }

  protected showStatus(status: string): Promise<boolean> {
    return restartListWith(this.router, this.route, { status });
  }

  protected async decide(entry: WhitelistEntry, decision: Decision): Promise<void> {
    this.busy.set(true);
    try {
      this.lastResult.set(
        await this.actions.send<WhitelistEntry>(
          `${WHITELIST_URL}/${entry.whitelistEntryId}/${decision}`,
          null,
          DONE[decision],
        ),
      );
      this.entries.reload();
    } finally {
      this.busy.set(false);
    }
  }

  protected noteOpening(entry: WhitelistEntry): (values: ReasonFormValues) => Promise<boolean> {
    return async ({ reason }) => {
      const result = await this.actions.send<{ readonly note: string }>(
        `${WHITELIST_URL}/${entry.whitelistEntryId}/note-reveals`,
        { reasonCode: reason },
        'Note opened; the opening is on record.',
      );
      const answer = result.answer;
      if (answer) {
        this.notes.update((earlier) => ({ ...earlier, [entry.whitelistEntryId]: answer.note }));
      }
      this.lastResult.set(result);
      return result.done;
    };
  }
}
