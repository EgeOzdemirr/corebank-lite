import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { ControlOutcome, NOTHING_TO_TEST } from './control';

/**
 * A run's outcome. One without a verdict says why, so that nobody takes it for a clean one, and nothing to test does not
 * look like a source nobody could read. An old clean verdict on an empty population is marked as one.
 */
@Component({
  selector: 'panel-outcome',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<span [class.reason]="outcome() !== 'EFFECTIVE' || onEmptyPopulation()">
    @if (reason() === nothingToTest) {
      {{ nothingToTest }} (no verdict)
    } @else {
      {{ outcome() }}
      @if (reason(); as why) {
        ({{ why }})
      }
      @if (onEmptyPopulation()) {
        (given on an empty population)
      }
    }
  </span>`,
})
export class Outcome {
  readonly outcome = input.required<ControlOutcome>();
  readonly reason = input<string | null>(null);
  readonly onEmptyPopulation = input(false);
  protected readonly nothingToTest = NOTHING_TO_TEST;
}
