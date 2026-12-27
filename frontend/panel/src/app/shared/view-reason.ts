import { ChangeDetectionStrategy, Component, input, model } from '@angular/core';
import { choiceFrom } from './choice';
import { ReasonForm, ReasonFormValues } from './reason-form';

/**
 * As ViewReason of account-service and transfer-service: why staff look at accounts, transfers and reversals. The
 * services record every page with it (ADR-0037).
 */
export const VIEW_REASONS = [
  'CUSTOMER_REQUEST',
  'TRANSACTION_REVIEW',
  'COMPLAINT',
  'INVESTIGATION',
] as const;
export type ViewReason = (typeof VIEW_REASONS)[number];

/** Asks why somebody looks at something, and then says that everything they open is recorded with it. */
@Component({
  selector: 'panel-view-reason',
  imports: [ReasonForm],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (reason(); as chosen) {
      <p class="reason">Viewed for {{ chosen }}; every page is recorded with your id.</p>
    } @else {
      <panel-reason-form
        [label]="label()"
        hint="Every page you open is recorded in the audit trail with your id, the reason and what is on it."
        [reasons]="reasons()"
        [action]="choose"
      />
    }
  `,
})
export class ViewReasonChoice<R extends string> {
  /** What the button says, such as "List the accounts". */
  readonly label = input('');
  /** What there is to choose from; each service has reasons of its own. */
  readonly reasons = input.required<readonly R[]>();
  readonly reason = model<R | undefined>();

  protected readonly choose = ({ reason }: ReasonFormValues): Promise<boolean> => {
    this.reason.set(choiceFrom(this.reasons(), reason));
    return Promise.resolve(this.reason() !== undefined);
  };
}
