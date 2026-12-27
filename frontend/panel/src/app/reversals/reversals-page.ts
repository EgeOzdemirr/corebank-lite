import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { StaffSession } from '../auth/staff-session';
import { ActionResult } from '../shared/action-error';
import { ActionNotice } from '../shared/action-notice';
import { ConfirmButton } from '../shared/confirm-button';
import { describeLoadError, pageNumberFrom, restartListWith } from '../shared/list-page';
import { MoneyPipe } from '../shared/money.pipe';
import { Pager } from '../shared/pager';
import { VIEW_REASONS, ViewReason, ViewReasonChoice } from '../shared/view-reason';
import { TransferDecisions } from '../transfers/transfer-decisions';
import {
  Reversal,
  REVERSAL_STATUSES,
  ReversalPage,
  reversalPageRequest,
  reversalStatusFrom,
} from './reversal';

/**
 * Reversal requests of every transfer (ADR-0016). Checkers and reversers see the queue; only checkers decide, and the
 * service refuses the requester and the transfer's own checker. Nothing is listed before a reason is chosen, which is
 * recorded with every page (ADR-0037).
 */
@Component({
  selector: 'panel-reversals-page',
  imports: [ActionNotice, ConfirmButton, DatePipe, MoneyPipe, Pager, ViewReasonChoice],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Reversals</h1>
    <label>
      Status
      <select #statusSelect (change)="showStatus(statusSelect.value)">
        <option value="" [selected]="statusFilter() === undefined">Every status</option>
        @for (status of statuses; track status) {
          <option [value]="status" [selected]="status === statusFilter()">{{ status }}</option>
        }
      </select>
    </label>
    <panel-view-reason label="List the reversals" [reasons]="viewReasons" [(reason)]="reason" />
    <panel-action-notice [result]="lastResult()" />
    @if (reversals.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (reversals.value(); as list) {
      @if (list.reversals.length === 0) {
        <p>No reversals on this page.</p>
      } @else {
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">Requested</th>
                <th scope="col">Transfer</th>
                <th scope="col">Reason</th>
                <th scope="col" class="amount">Amount</th>
                <th scope="col">Status</th>
                <th scope="col">Requester</th>
                <th scope="col">Checker</th>
                @if (canDecide()) {
                  <th scope="col">Decision</th>
                }
              </tr>
            </thead>
            <tbody>
              @for (reversal of list.reversals; track reversal.reversalId) {
                <tr>
                  <td>{{ reversal.requestedAt | date: 'yyyy-MM-dd HH:mm' }}</td>
                  <td class="iban">{{ reversal.transferId }}</td>
                  <td>{{ reversal.reasonCode }}</td>
                  <td class="amount">{{ reversal.amount | money }}</td>
                  <td>
                    {{ reversal.status }}
                    @if (reversal.rejectionCode) {
                      <span class="reason">({{ reversal.rejectionCode }})</span>
                    }
                  </td>
                  <td>{{ reversal.requesterUserId }}</td>
                  <td>{{ reversal.checkerUserId ?? '-' }}</td>
                  @if (canDecide()) {
                    <td class="actions">
                      @if (reversal.status === 'PENDING_APPROVAL') {
                        <panel-confirm-button
                          label="Approve"
                          [question]="'Move ' + (reversal.amount | money) + ' back?'"
                          [disabled]="busy()"
                          (confirmed)="decide(reversal, 'approve')"
                        />
                        <panel-confirm-button
                          label="Reject"
                          question="Reject this reversal?"
                          [disabled]="busy()"
                          (confirmed)="decide(reversal, 'reject')"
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
      <panel-pager [page]="list.page" [size]="list.size" [total]="list.totalReversals" />
    } @else if (reason()) {
      <p>Loading…</p>
    }
  `,
})
export class ReversalsPage {
  /** The query parameters, bound by the router. */
  readonly page = input<string>();
  readonly status = input<string>();

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly decisions = inject(TransferDecisions);
  private readonly session = inject(StaffSession);

  protected readonly statuses = REVERSAL_STATUSES;
  protected readonly statusFilter = computed(() => reversalStatusFrom(this.status()));
  private readonly pageNumber = computed(() => pageNumberFrom(this.page()));
  protected readonly viewReasons = VIEW_REASONS;
  protected readonly reason = signal<ViewReason | undefined>(undefined);
  protected readonly reversals = httpResource<ReversalPage>(() => {
    const reason = this.reason();
    return reason === undefined
      ? undefined
      : reversalPageRequest(this.pageNumber(), this.statusFilter(), reason);
  });
  protected readonly canDecide = computed(() => this.session.roles().includes('TRANSFER_APPROVE'));
  protected readonly busy = signal(false);
  protected readonly lastResult = signal<ActionResult | undefined>(undefined);
  protected readonly loadError = describeLoadError;

  protected showStatus(status: string): Promise<boolean> {
    return restartListWith(this.router, this.route, { status: reversalStatusFrom(status) ?? null });
  }

  protected async decide(reversal: Reversal, decision: 'approve' | 'reject'): Promise<void> {
    this.busy.set(true);
    try {
      const result =
        decision === 'approve'
          ? await this.decisions.approveReversal(reversal)
          : await this.decisions.rejectReversal(reversal);
      this.lastResult.set(result);
      this.reversals.reload();
    } finally {
      this.busy.set(false);
    }
  }
}
