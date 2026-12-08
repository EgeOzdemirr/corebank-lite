import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { ActionResult } from './action-error';

/** The outcome of the last action: announced politely when done, as an alert when refused or unknown. */
@Component({
  selector: 'panel-action-notice',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (result(); as shown) {
      @if (shown.done) {
        <p class="notice done" role="status">{{ shown.message }}</p>
      } @else {
        <p class="notice failed" role="alert">{{ shown.message }}</p>
      }
    }
  `,
})
export class ActionNotice {
  readonly result = input<ActionResult | undefined>();
}
