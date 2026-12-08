import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { ActionResult } from '../shared/action-error';
import { ActionNotice } from '../shared/action-notice';
import { ConfirmButton } from '../shared/confirm-button';
import { describeLoadError, pageNumberFrom } from '../shared/list-page';
import { MoneyPipe } from '../shared/money.pipe';
import { Pager } from '../shared/pager';
import { Transfer, TransferPage, transferPageRequest } from '../transfers/transfer';
import { TransferDecisions } from '../transfers/transfer-decisions';

/** The checkers' queue: transfers above the approval threshold that wait for a second person (maker-checker). */
@Component({
  selector: 'panel-approvals-page',
  imports: [ActionNotice, ConfirmButton, DatePipe, MoneyPipe, Pager],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Transfers waiting for approval</h1>
    <panel-action-notice [result]="lastResult()" />
    @if (queue.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (queue.value(); as list) {
      @if (list.transfers.length === 0) {
        <p>Nothing waits for approval.</p>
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
                <th scope="col">Maker</th>
                <th scope="col">Decision</th>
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
                  <td>{{ transfer.makerUserId }}</td>
                  <td class="actions">
                    <panel-confirm-button
                      label="Approve"
                      [question]="'Approve and post ' + (transfer.amount | money) + '?'"
                      [disabled]="busy()"
                      (confirmed)="decide(transfer, 'approve')"
                    />
                    <panel-confirm-button
                      label="Reject"
                      question="Reject this transfer?"
                      [disabled]="busy()"
                      (confirmed)="decide(transfer, 'reject')"
                    />
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
      <panel-pager [page]="list.page" [size]="list.size" [total]="list.totalTransfers" />
    } @else {
      <p>Loading…</p>
    }
  `,
})
export class ApprovalsPage {
  /** The query parameter, bound by the router. */
  readonly page = input<string>();

  private readonly decisions = inject(TransferDecisions);
  private readonly pageNumber = computed(() => pageNumberFrom(this.page()));
  protected readonly queue = httpResource<TransferPage>(() =>
    transferPageRequest(this.pageNumber(), 'PENDING_APPROVAL'),
  );
  protected readonly busy = signal(false);
  protected readonly lastResult = signal<ActionResult | undefined>(undefined);
  protected readonly loadError = describeLoadError;

  /** One decision at a time; the queue is read again afterwards, whatever the answer. */
  protected async decide(transfer: Transfer, decision: 'approve' | 'reject'): Promise<void> {
    this.busy.set(true);
    try {
      const result =
        decision === 'approve'
          ? await this.decisions.approveTransfer(transfer.transferId)
          : await this.decisions.rejectTransfer(transfer.transferId);
      this.lastResult.set(result);
      this.queue.reload();
    } finally {
      this.busy.set(false);
    }
  }
}
