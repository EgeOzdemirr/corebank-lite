import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MoneyPipe } from '../shared/money.pipe';
import { shortId } from '../shared/short-id';
import { AlertSummary } from './alert';

/** Alerts as rows, each leading to its own page; optionally with one action on each. */
@Component({
  selector: 'panel-alert-table',
  imports: [DatePipe, MoneyPipe, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="table-scroll">
      <table>
        <thead>
          <tr>
            <th scope="col">Detected</th>
            <th scope="col">Alert</th>
            <th scope="col">Rule</th>
            <th scope="col">Account</th>
            <th scope="col">Customer</th>
            <th scope="col" class="amount">Transfers</th>
            <th scope="col" class="amount">Total</th>
            <th scope="col" class="amount">Score</th>
            <th scope="col">Status</th>
            @if (actionLabel()) {
              <th scope="col">Action</th>
            }
          </tr>
        </thead>
        <tbody>
          @for (alert of alerts(); track alert.alertId) {
            <tr>
              <td>{{ alert.detectedAt | date: 'yyyy-MM-dd HH:mm' }}</td>
              <td class="iban">
                <a [routerLink]="['/aml-alerts', alert.alertId]" [title]="alert.alertId">{{
                  shortId(alert.alertId)
                }}</a>
              </td>
              <td>{{ alert.ruleId }} v{{ alert.ruleVersion }}</td>
              <td class="iban" [title]="alert.accountId">{{ shortId(alert.accountId) }}</td>
              <td class="iban">
                @if (alert.customerId; as customerId) {
                  <a [routerLink]="['/aml-customers', customerId]" [title]="customerId">{{
                    shortId(customerId)
                  }}</a>
                } @else {
                  not known yet
                }
              </td>
              <td class="amount">{{ alert.transferCount }}</td>
              <td class="amount">{{ alert.totalAmount | money }}</td>
              <td class="amount">{{ alert.score }}</td>
              <td>
                @if (alert.caseId; as caseId) {
                  <a [routerLink]="['/aml-cases', caseId]">{{ alert.status }}</a>
                } @else {
                  {{ alert.status }}
                }
              </td>
              @if (actionLabel(); as label) {
                <td class="actions">
                  <button type="button" [disabled]="disabled()" (click)="chosen.emit(alert)">
                    {{ label }}
                  </button>
                </td>
              }
            </tr>
          }
        </tbody>
      </table>
    </div>
  `,
})
export class AlertTable {
  readonly alerts = input.required<readonly AlertSummary[]>();
  readonly actionLabel = input<string>();
  readonly disabled = input(false);
  readonly chosen = output<AlertSummary>();
  protected readonly shortId = shortId;
}
