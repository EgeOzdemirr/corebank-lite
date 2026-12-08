import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { describeLoadError, pageNumberFrom } from '../shared/list-page';
import { MoneyPipe } from '../shared/money.pipe';
import { Pager } from '../shared/pager';
import {
  TRANSFER_STATUSES,
  TransferPage,
  transferPageRequest,
  transferStatusFrom,
} from './transfer';

/** Every customer's transfers, newest first, optionally of one status, for the reviewers (checkers, reversers). */
@Component({
  selector: 'panel-transfers-page',
  imports: [DatePipe, MoneyPipe, Pager],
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
export class TransfersPage {
  /** The query parameters, bound by the router. */
  readonly page = input<string>();
  readonly status = input<string>();

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly statuses = TRANSFER_STATUSES;
  protected readonly statusFilter = computed(() => transferStatusFrom(this.status()));
  private readonly pageNumber = computed(() => pageNumberFrom(this.page()));
  protected readonly transfers = httpResource<TransferPage>(() =>
    transferPageRequest(this.pageNumber(), this.statusFilter()),
  );
  protected readonly loadError = describeLoadError;

  /** A new filter starts again on the first page. */
  protected showStatus(status: string): Promise<boolean> {
    return this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { status: transferStatusFrom(status) ?? null, page: null },
      queryParamsHandling: 'merge',
    });
  }
}
