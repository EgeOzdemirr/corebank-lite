import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { ReasonForm, ReasonFormValues } from '../shared/reason-form';
import { REASON_LIMITS, ReviewedAccount, ReviewVerdict } from './access-review';

/** Sends a verdict with its reason and says whether it was accepted. */
export type DecideOnAccess = (
  account: ReviewedAccount,
  verdict: ReviewVerdict,
  reason: string,
) => Promise<boolean>;

/** The two verdicts on one account, each with the reason it needs. */
@Component({
  selector: 'panel-access-decision-form',
  imports: [ReasonForm],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="decisions">
      <panel-reason-form
        label="Keep"
        [withNote]="true"
        [noteLimits]="limits"
        [disabled]="disabled()"
        [action]="keep"
      />
      <panel-reason-form
        label="Recommend removal"
        [withNote]="true"
        [noteLimits]="limits"
        [disabled]="disabled()"
        [action]="remove"
      />
    </div>
  `,
})
export class AccessDecisionForm {
  readonly account = input.required<ReviewedAccount>();
  readonly decide = input.required<DecideOnAccess>();
  readonly disabled = input(false);
  protected readonly limits = REASON_LIMITS;

  protected readonly keep = ({ note }: ReasonFormValues): Promise<boolean> =>
    this.decide()(this.account(), 'KEEP', note);
  protected readonly remove = ({ note }: ReasonFormValues): Promise<boolean> =>
    this.decide()(this.account(), 'REMOVE', note);
}
