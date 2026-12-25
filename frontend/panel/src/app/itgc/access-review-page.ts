import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { StaffSession } from '../auth/staff-session';
import { ActionResult } from '../shared/action-error';
import { ActionNotice } from '../shared/action-notice';
import { describeLoadError } from '../shared/list-page';
import { StaffActions } from '../shared/staff-actions';
import { AccessDecisionForm, DecideOnAccess } from './access-decision-form';
import { ACCESS_REVIEWS_URL, AccessReview, accountsFor } from './access-review';

/**
 * One access review, account by account (ADR-0033). A person is offered the accounts that are theirs to decide on,
 * never their own. A verdict changes nothing in Keycloak: a removal is a recommendation that ITGC-AR-01 follows up.
 */
@Component({
  selector: 'panel-access-review-page',
  imports: [AccessDecisionForm, ActionNotice, DatePipe, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Access review</h1>
    <p><a routerLink="/itgc-access-reviews">All access reviews</a></p>
    <panel-action-notice [result]="lastResult()" />
    @if (review.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (review.value(); as found) {
      <p>
        Status: {{ found.status }}. Opened by {{ session.label(found.openedBy) }} on
        {{ found.openedAt | date: 'yyyy-MM-dd HH:mm' }}, with the accounts as they were then.
      </p>
      <p>
        Decided: {{ decidedCount() }} of {{ found.accounts.length }}. For you to decide:
        {{ mine().length }}.
      </p>
      <label>
        <input
          #mineOnlyBox
          type="checkbox"
          [checked]="mineOnly()"
          (change)="mineOnly.set(mineOnlyBox.checked)"
        />
        Only those for me to decide
      </label>
      <div class="table-scroll">
        <table>
          <thead>
            <tr>
              <th scope="col">Login</th>
              <th scope="col">Employee</th>
              <th scope="col">Roles</th>
              <th scope="col">Decision</th>
            </tr>
          </thead>
          <tbody>
            @for (account of shown(); track account.accountId) {
              <tr>
                <td [title]="account.accountId">
                  {{ account.login }}
                  @if (!account.enabled) {
                    <span class="reason">disabled</span>
                  }
                </td>
                <td>
                  @if (account.employeeId) {
                    {{ account.employeeId }}, {{ account.title }}
                  } @else {
                    <span class="reason">nobody's</span>
                  }
                </td>
                <td>{{ account.realmRoles.join(', ') || 'none' }}</td>
                <td>
                  @if (account.decision; as decision) {
                    <strong>{{ decision.verdict }}</strong> by
                    {{ session.label(decision.decidedBy) }} on
                    {{ decision.decidedAt | date: 'yyyy-MM-dd HH:mm' }}
                    <blockquote class="note">{{ decision.reason }}</blockquote>
                  } @else if (mine().includes(account)) {
                    <panel-access-decision-form
                      [account]="account"
                      [decide]="decide"
                      [disabled]="busy()"
                    />
                  } @else {
                    not decided
                  }
                </td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    } @else {
      <p>Loading…</p>
    }
  `,
})
export class AccessReviewPage {
  /** The route's parameter, bound by the router. */
  readonly reviewId = input.required<string>();

  private readonly actions = inject(StaffActions);
  protected readonly session = inject(StaffSession);

  protected readonly loadError = describeLoadError;
  protected readonly busy = signal(false);
  protected readonly mineOnly = signal(false);
  protected readonly lastResult = linkedSignal<string, ActionResult | undefined>({
    source: this.reviewId,
    computation: () => undefined,
  });
  private readonly url = computed(
    () => `${ACCESS_REVIEWS_URL}/${encodeURIComponent(this.reviewId())}`,
  );
  protected readonly review = httpResource<AccessReview>(() => this.url());
  private readonly accounts = computed(() =>
    this.review.hasValue() ? this.review.value().accounts : [],
  );
  protected readonly decidedCount = computed(
    () => this.accounts().filter((account) => account.decision !== null).length,
  );
  protected readonly mine = computed(() =>
    this.review.hasValue()
      ? accountsFor(this.review.value(), this.session.userId(), this.session.roles())
      : [],
  );
  protected readonly shown = computed(() => (this.mineOnly() ? this.mine() : this.accounts()));

  protected readonly decide: DecideOnAccess = async (account, verdict, reason) => {
    this.busy.set(true);
    try {
      const result = await this.actions.send(
        `${this.url()}/accounts/${encodeURIComponent(account.accountId)}/decision`,
        { verdict, reason },
        `${account.login}: ${verdict} recorded.`,
      );
      this.lastResult.set(result);
      this.review.reload();
      return result.done;
    } finally {
      this.busy.set(false);
    }
  };
}
