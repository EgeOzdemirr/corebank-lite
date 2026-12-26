import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { StaffSession } from '../auth/staff-session';
import { ActionResult } from '../shared/action-error';
import { ActionNotice } from '../shared/action-notice';
import { ConfirmButton } from '../shared/confirm-button';
import { describeLoadError } from '../shared/list-page';
import { StaffActions } from '../shared/staff-actions';
import { ACCESS_REVIEWS_URL, AccessReview, AccessReviewSummary } from './access-review';

/** The access review campaigns, newest first (ADR-0033); a control reviewer opens the next one here. */
@Component({
  selector: 'panel-access-reviews-page',
  imports: [ActionNotice, ConfirmButton, DatePipe, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Access reviews</h1>
    <panel-action-notice [result]="lastResult()" />
    @if (opensReviews()) {
      <panel-confirm-button
        label="Open a review"
        question="It takes every account as it is now, and replaces an unfinished review."
        [disabled]="busy()"
        (confirmed)="open()"
      />
    }
    @if (reviews.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (reviews.value(); as list) {
      @if (list.reviews.length === 0) {
        <p>No access review has been opened yet.</p>
      } @else {
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">Opened</th>
                <th scope="col">Opened by</th>
                <th scope="col">Status</th>
                <th scope="col" class="amount">Accounts</th>
                <th scope="col" class="amount">Decided</th>
                <th scope="col" class="amount">To be removed</th>
              </tr>
            </thead>
            <tbody>
              @for (review of list.reviews; track review.id) {
                <tr>
                  <td>
                    <a [routerLink]="['/itgc-access-reviews', review.id]">{{
                      review.openedAt | date: 'yyyy-MM-dd HH:mm'
                    }}</a>
                  </td>
                  <td>{{ session.label(review.openedBy) }}</td>
                  <td>{{ review.status }}</td>
                  <td class="amount">{{ review.accountCount }}</td>
                  <td class="amount">{{ review.decidedCount }}</td>
                  <td class="amount">{{ review.removalCount }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    } @else {
      <p>Loading…</p>
    }
  `,
})
export class AccessReviewsPage {
  private readonly router = inject(Router);
  private readonly actions = inject(StaffActions);
  protected readonly session = inject(StaffSession);

  protected readonly loadError = describeLoadError;
  protected readonly opensReviews = computed(() => this.session.roles().includes('ITGC_REVIEWER'));
  protected readonly busy = signal(false);
  protected readonly lastResult = signal<ActionResult | undefined>(undefined);
  protected readonly reviews = httpResource<{ readonly reviews: readonly AccessReviewSummary[] }>(
    () => ACCESS_REVIEWS_URL,
  );

  protected async open(): Promise<void> {
    this.busy.set(true);
    try {
      const result = await this.actions.send<AccessReview>(
        ACCESS_REVIEWS_URL,
        null,
        'Access review opened.',
      );
      this.lastResult.set(result);
      if (result.answer) {
        await this.router.navigate(['/itgc-access-reviews', result.answer.id]);
      }
    } finally {
      this.busy.set(false);
    }
  }
}
