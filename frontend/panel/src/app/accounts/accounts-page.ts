import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { describeLoadError, pageNumberFrom } from '../shared/list-page';
import { MoneyPipe } from '../shared/money.pipe';
import { Pager } from '../shared/pager';
import { AccountPage, accountPageRequest } from './account';

/** Every account with its balance, newest first, for account administrators. */
@Component({
  selector: 'panel-accounts-page',
  imports: [DatePipe, MoneyPipe, Pager],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Accounts</h1>
    @if (accounts.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (accounts.value(); as list) {
      @if (list.accounts.length === 0) {
        <p>No accounts on this page.</p>
      } @else {
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">IBAN</th>
                <th scope="col">Holder</th>
                <th scope="col">Type</th>
                <th scope="col">Status</th>
                <th scope="col" class="amount">Balance</th>
                <th scope="col">Opened</th>
              </tr>
            </thead>
            <tbody>
              @for (account of list.accounts; track account.accountId) {
                <tr>
                  <td class="iban">{{ account.iban }}</td>
                  <td>{{ account.holderName }}</td>
                  <td>{{ account.accountType }}</td>
                  <td>{{ account.status }}</td>
                  <td class="amount">{{ account.balance | money }}</td>
                  <td>{{ account.openedAt | date: 'yyyy-MM-dd HH:mm' }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
      <panel-pager [page]="list.page" [size]="list.size" [total]="list.totalAccounts" />
    } @else {
      <p>Loading…</p>
    }
  `,
})
export class AccountsPage {
  /** The query parameter, bound by the router. */
  readonly page = input<string>();

  private readonly pageNumber = computed(() => pageNumberFrom(this.page()));
  protected readonly accounts = httpResource<AccountPage>(() =>
    accountPageRequest(this.pageNumber()),
  );
  protected readonly loadError = describeLoadError;
}
