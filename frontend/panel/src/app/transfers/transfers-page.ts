import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { StaffSession } from '../auth/staff-session';
import { ReversalReason } from '../reversals/reversal';
import { ReversalRequestButton } from '../reversals/reversal-request-button';
import { ActionResult } from '../shared/action-error';
import { ActionNotice } from '../shared/action-notice';
import { describeLoadError, pageNumberFrom, restartListWith } from '../shared/list-page';
import { MoneyPipe } from '../shared/money.pipe';
import { Pager } from '../shared/pager';
import { VIEW_REASONS, ViewReason, ViewReasonChoice } from '../shared/view-reason';
import { TransferDecisions } from './transfer-decisions';
import {
  Transfer,
  TRANSFER_STATUSES,
  TransferPage,
  transferPageRequest,
  transferStatusFrom,
} from './transfer';

/**
 * Every customer's transfers, newest first, optionally of one status, for the reviewers (checkers, reversers). Nothing is
 * listed before a reason is chosen; transfer-service records every page with it (ADR-0037).
 */
@Component({
  selector: 'panel-transfers-page',
  imports: [ActionNotice, DatePipe, MoneyPipe, Pager, ReversalRequestButton, ViewReasonChoice],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Transfers</h1>
    <label>
      Status
      <select #statusSelect (change)="showStatus(statusSelect.value)">
        <option value="" [selected]="statusFilter() === undefined">Every status</option>
        @for (status of statuses; track status) {
          <option [value]="status" [selected]="status === statusFilter()">{{ status }}</option>
        }
      </select>
    </label>
    <panel-view-reason label="List the transfers" [reasons]="viewReasons" [(reason)]="reason" />
    <panel-action-notice [result]="lastResult()" />
    @if (transfers.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (transfers.value(); as list) {
      @if (list.transfers.length === 0) {
        <p>No transfers on this page.</p>
      } @else {
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">Requested</th>
                <th scope="col">From</th>
                <th scope="col">To</th>
                <th scope="col">Beneficiary</th>
                <th scope="col" class="amount">Amount</th>
                <th scope="col">Channel</th>
                <th scope="col">Status</th>
                <th scope="col">Maker</th>
                <th scope="col">Checker</th>
                @if (canRequestReversal()) {
                  <th scope="col">Reversal</th>
                }
              </tr>
            </thead>
            <tbody>
              @for (transfer of list.transfers; track transfer.transferId) {
                <tr>
                  <td>{{ transfer.requestedAt | date: 'yyyy-MM-dd HH:mm' }}</td>
                  <td class="iban">{{ transfer.source.iban }}</td>
                  <td class="iban">{{ transfer.target.iban }}</td>
                  <td>{{ transfer.beneficiaryName }}</td>
                  <td class="amount">{{ transfer.amount | money }}</td>
                  <td>{{ transfer.channel }}</td>
                  <td>
                    {{ transfer.status }}
                    @if (transfer.failureCode) {
                      <span class="reason">({{ transfer.failureCode }})</span>
                    }
                  </td>
                  <td>{{ transfer.makerUserId }}</td>
                  <td>{{ transfer.checkerUserId ?? '-' }}</td>
                  @if (canRequestReversal()) {
                    <td class="actions">
                      @if (transfer.status === 'POSTED') {
                        <panel-reversal-request-button
                          [disabled]="busy()"
                          (requested)="requestReversal(transfer, $event)"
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
      <panel-pager [page]="list.page" [size]="list.size" [total]="list.totalTransfers" />
    } @else if (reason()) {
      <p>Loading…</p>
    }
  `,
})
export class TransfersPage {
  /** The query parameters, bound by the router. */
  readonly page = input<string>();
  readonly status = input<string>();

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly decisions = inject(TransferDecisions);
  private readonly session = inject(StaffSession);

  protected readonly statuses = TRANSFER_STATUSES;
  protected readonly statusFilter = computed(() => transferStatusFrom(this.status()));
  private readonly pageNumber = computed(() => pageNumberFrom(this.page()));
  protected readonly viewReasons = VIEW_REASONS;
  protected readonly reason = signal<ViewReason | undefined>(undefined);
  protected readonly transfers = httpResource<TransferPage>(() => {
    const reason = this.reason();
    return reason === undefined
      ? undefined
      : transferPageRequest(this.pageNumber(), this.statusFilter(), reason);
  });
  protected readonly loadError = describeLoadError;
  protected readonly canRequestReversal = computed(() =>
    this.session.roles().includes('TRANSFER_REVERSE'),
  );
  protected readonly busy = signal(false);
  protected readonly lastResult = signal<ActionResult | undefined>(undefined);

  protected showStatus(status: string): Promise<boolean> {
    return restartListWith(this.router, this.route, { status: transferStatusFrom(status) ?? null });
  }

  /** The reversal waits for a checker; the list is read again so the request's effect shows. */
  protected async requestReversal(transfer: Transfer, reason: ReversalReason): Promise<void> {
    this.busy.set(true);
    try {
      this.lastResult.set(await this.decisions.requestReversal(transfer.transferId, reason));
      this.transfers.reload();
    } finally {
      this.busy.set(false);
    }
  }
}
