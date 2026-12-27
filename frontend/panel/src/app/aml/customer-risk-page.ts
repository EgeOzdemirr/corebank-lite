import { DatePipe } from '@angular/common';
import { HttpErrorResponse, httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { describeLoadError } from '../shared/list-page';
import { shortId } from '../shared/short-id';
import { ViewReasonChoice } from '../shared/view-reason';
import { RiskScore, riskScoreUrl } from './risk-score';
import { AML_VIEW_REASONS, AmlViews, asksForReason } from './aml-views';

const NOT_FOUND = 404;

/** A customer's risk score and what it is made of (ADR-0028, K20): each alert's weight and what its age leaves of it. */
@Component({
  selector: 'panel-customer-risk-page',
  imports: [DatePipe, RouterLink, ViewReasonChoice],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Customer risk</h1>
    <p class="iban">{{ customerId() }}</p>
    @if (asksForReason(risk.error())) {
      <panel-view-reason label="Show the score" [reasons]="viewReasons" [(reason)]="views.reason" />
    } @else if (risk.error(); as error) {
      <p role="alert">{{ describe(error) }}</p>
    } @else if (risk.value(); as found) {
      <p>
        Score <strong>{{ found.score }}</strong>, calculated
        {{ found.calculatedAt | date: 'yyyy-MM-dd HH:mm' }} with model version
        {{ found.modelVersion }}.
      </p>
      <div class="table-scroll">
        <table>
          <thead>
            <tr>
              <th scope="col">Detected</th>
              <th scope="col">Alert</th>
              <th scope="col">Rule</th>
              <th scope="col" class="amount">Weight</th>
              <th scope="col" class="amount">Left after its age</th>
              <th scope="col" class="amount">Contribution</th>
            </tr>
          </thead>
          <tbody>
            @for (line of found.contributions; track line.alertId) {
              <tr>
                <td>{{ line.detectedAt | date: 'yyyy-MM-dd HH:mm' }}</td>
                <td class="iban">
                  <a [routerLink]="['/aml-alerts', line.alertId]" [title]="line.alertId">{{
                    shortId(line.alertId)
                  }}</a>
                </td>
                <td>{{ line.ruleId }} v{{ line.ruleVersion }}</td>
                <td class="amount">{{ line.weight }}</td>
                <td class="amount">{{ line.decay }}</td>
                <td class="amount">{{ line.contribution }}</td>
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
export class CustomerRiskPage {
  /** The route's parameter, bound by the router. */
  readonly customerId = input.required<string>();
  protected readonly views = inject(AmlViews);
  protected readonly viewReasons = AML_VIEW_REASONS;
  protected readonly asksForReason = asksForReason;
  protected readonly shortId = shortId;
  protected readonly risk = httpResource<RiskScore>(() =>
    this.views.one(riskScoreUrl(this.customerId())),
  );

  protected describe(error: unknown): string {
    return error instanceof HttpErrorResponse && error.status === NOT_FOUND
      ? 'No score is kept for this customer: no alert on a known account, or the next calculation is still to come.'
      : describeLoadError(error);
  }
}
