import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { choiceFrom } from '../shared/choice';
import { describeLoadError, pageNumberFrom, restartListWith } from '../shared/list-page';
import { Pager } from '../shared/pager';
import { ALERT_STATUSES, ALERTS_URL, AlertSummary } from './alert';
import { AlertTable } from './alert-table';
import { amlListRequest, AmlPage } from './aml-page';

/** The alert queue (ADR-0032): alerts nobody has decided on first, the one detected first at the top. */
@Component({
  selector: 'panel-alerts-page',
  imports: [AlertTable, Pager],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Alerts</h1>
    <label>
      Status
      <select #statusSelect (change)="showStatus(statusSelect.value)">
        @for (choice of statuses; track choice) {
          <option [value]="choice" [selected]="choice === statusFilter()">{{ choice }}</option>
        }
      </select>
    </label>
    @if (alerts.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (alerts.value(); as list) {
      @if (list.items.length === 0) {
        <p>No alerts on this page.</p>
      } @else {
        <panel-alert-table [alerts]="list.items" />
      }
      <panel-pager [page]="list.page" [size]="list.size" [total]="list.totalItems" />
    } @else {
      <p>Loading…</p>
    }
  `,
})
export class AlertsPage {
  /** The query parameters, bound by the router. */
  readonly page = input<string>();
  readonly status = input<string>();

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly statuses = ALERT_STATUSES;
  protected readonly loadError = describeLoadError;
  protected readonly statusFilter = computed(
    () => choiceFrom(ALERT_STATUSES, this.status()) ?? 'NEW',
  );
  protected readonly alerts = httpResource<AmlPage<AlertSummary>>(() =>
    amlListRequest(ALERTS_URL, pageNumberFrom(this.page()), this.statusFilter()),
  );

  protected showStatus(status: string): Promise<boolean> {
    return restartListWith(this.router, this.route, { status });
  }
}
