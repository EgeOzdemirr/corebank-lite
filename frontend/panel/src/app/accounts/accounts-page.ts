import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { choiceFrom } from '../shared/choice';
import { describeLoadError, pageNumberFrom } from '../shared/list-page';
import { MoneyPipe } from '../shared/money.pipe';
import { Pager } from '../shared/pager';
import { ReasonForm, ReasonFormValues } from '../shared/reason-form';
import { AccountPage, accountPageRequest, VIEW_REASONS, ViewReason } from './account';

/**
 * Every account with its balance, newest first, for account administrators. Nothing is listed before a reason is chosen,
 * once per visit to the page: account-service records every page with the viewer and the reason (ADR-0037).
 */
@Component({
  selector: 'panel-accounts-page',
  imports: [DatePipe, MoneyPipe, Pager, ReasonForm],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Accounts</h1>
    @if (reason(); as chosen) {
      <p class="reason">Viewed for {{ chosen }}; every page is recorded with your id.</p>
    }
    @if (reason() === undefined) {
      <panel-reason-form
        label="List the accounts"
        hint="Every page you open is recorded in the audit trail with your id, the reason and the accounts on it."
        [reasons]="viewReasons"
        [action]="startViewing"
      />
    } @else if (accounts.error(); as error) {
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
  protected readonly viewReasons = VIEW_REASONS;
  protected readonly reason = signal<ViewReason | undefined>(undefined);
  protected readonly accounts = httpResource<AccountPage>(() => {
    const reason = this.reason();
    return reason === undefined ? undefined : accountPageRequest(this.pageNumber(), reason);
  });
  protected readonly loadError = describeLoadError;

  protected readonly startViewing = ({ reason }: ReasonFormValues): Promise<boolean> => {
    this.reason.set(choiceFrom(VIEW_REASONS, reason));
    return Promise.resolve(this.reason() !== undefined);
  };
}
