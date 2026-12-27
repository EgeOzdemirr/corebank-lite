import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ActionResult } from '../shared/action-error';
import { ActionNotice } from '../shared/action-notice';
import { ConfirmButton } from '../shared/confirm-button';
import { describeLoadError, pageNumberFrom } from '../shared/list-page';
import { Pager } from '../shared/pager';
import { shortId } from '../shared/short-id';
import { ALERTS_URL, Dismissal, DISMISSAL_REVIEWS_URL, DismissalToReview } from './alert';
import { StaffActions } from '../shared/staff-actions';
import { ViewReasonChoice } from '../shared/view-reason';
import { AmlPage } from './aml-page';
import { AmlStaff } from './aml-staff';
import { AML_VIEW_REASONS, AmlViews } from './aml-views';

/** The sample of dismissed alerts a supervisor checks (ADR-0032). The alert's own page has the facts and the note. */
@Component({
  selector: 'panel-dismissal-reviews-page',
  imports: [ActionNotice, ConfirmButton, DatePipe, Pager, RouterLink, ViewReasonChoice],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Dismissal reviews</h1>
    <p>A random sample of the alerts one analyst dismissed. Read the alert before you decide.</p>
    <panel-view-reason
      label="List the dismissals"
      [reasons]="viewReasons"
      [(reason)]="views.reason"
    />
    <panel-action-notice [result]="lastResult()" />
    @if (reviews.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (reviews.value(); as list) {
      @if (list.items.length === 0) {
        <p>No dismissals wait for a review.</p>
      } @else {
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">Dismissed</th>
                <th scope="col">Alert</th>
                <th scope="col">Rule</th>
                <th scope="col">Reason</th>
                <th scope="col">Analyst</th>
                <th scope="col">Decision</th>
              </tr>
            </thead>
            <tbody>
              @for (item of list.items; track item.alert.alertId) {
                <tr>
                  <td>{{ item.dismissal?.dismissedAt | date: 'yyyy-MM-dd HH:mm' }}</td>
                  <td class="iban">
                    <a
                      [routerLink]="['/aml-alerts', item.alert.alertId]"
                      [title]="item.alert.alertId"
                      >{{ shortId(item.alert.alertId) }}</a
                    >
                  </td>
                  <td>{{ item.alert.ruleId }} v{{ item.alert.ruleVersion }}</td>
                  <td>{{ item.dismissal?.reasonCode }}</td>
                  <td>{{ staff.label(item.dismissal?.dismissedBy ?? null) }}</td>
                  <td class="actions">
                    <panel-confirm-button
                      label="Uphold"
                      question="Uphold this dismissal?"
                      [disabled]="busy()"
                      (confirmed)="review(item, 'UPHELD', 'Dismissal upheld.')"
                    />
                    <panel-confirm-button
                      label="Overturn"
                      question="Overturn it? The alert goes back to the queue."
                      [disabled]="busy()"
                      (confirmed)="
                        review(item, 'OVERTURNED', 'Dismissal overturned; the alert is new again.')
                      "
                    />
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
      <panel-pager [page]="list.page" [size]="list.size" [total]="list.totalItems" />
    } @else if (views.reason()) {
      <p>Loading…</p>
    }
  `,
})
export class DismissalReviewsPage {
  /** The query parameter, bound by the router. */
  readonly page = input<string>();

  protected readonly views = inject(AmlViews);
  protected readonly viewReasons = AML_VIEW_REASONS;
  private readonly actions = inject(StaffActions);
  protected readonly staff = inject(AmlStaff);
  protected readonly shortId = shortId;
  protected readonly loadError = describeLoadError;
  protected readonly reviews = httpResource<AmlPage<DismissalToReview>>(() =>
    this.views.list(DISMISSAL_REVIEWS_URL, pageNumberFrom(this.page())),
  );
  protected readonly busy = signal(false);
  protected readonly lastResult = signal<ActionResult | undefined>(undefined);

  constructor() {
    this.views.startVisit();
  }

  protected async review(item: DismissalToReview, verdict: string, done: string): Promise<void> {
    this.busy.set(true);
    try {
      this.lastResult.set(
        await this.actions.send<Dismissal>(
          `${ALERTS_URL}/${item.alert.alertId}/dismissal-review`,
          { verdict },
          done,
        ),
      );
      this.reviews.reload();
    } finally {
      this.busy.set(false);
    }
  }
}
