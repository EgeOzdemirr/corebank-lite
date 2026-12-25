import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { ControlOutcome } from './control';

/** A run's outcome; one without its source says why, so that nobody takes it for a clean one. */
@Component({
  selector: 'panel-outcome',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<span [class.reason]="outcome() !== 'EFFECTIVE'"
    >{{ outcome() }}
    @if (reason(); as why) {
      ({{ why }})
    }
  </span>`,
})
export class Outcome {
  readonly outcome = input.required<ControlOutcome>();
  readonly reason = input<string | null>(null);
}
