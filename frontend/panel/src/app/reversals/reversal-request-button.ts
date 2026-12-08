import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';
import { REVERSAL_REASONS, ReversalReason } from './reversal';

/** Asks for one of the fixed reason codes before a reversal is requested; there is no free text (ADR-0016). */
@Component({
  selector: 'panel-reversal-request-button',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (asking()) {
      <span class="confirm">
        <label>
          Reason
          <select #reasonSelect (change)="reason.set(reasonFrom(reasonSelect.value))">
            <option value="" selected disabled>Choose…</option>
            @for (choice of reasons; track choice) {
              <option [value]="choice">{{ choice }}</option>
            }
          </select>
        </label>
        <button type="button" [disabled]="disabled() || reason() === undefined" (click)="request()">
          Request reversal
        </button>
        <button type="button" (click)="cancel()">Cancel</button>
      </span>
    } @else {
      <button type="button" [disabled]="disabled()" (click)="asking.set(true)">Reverse…</button>
    }
  `,
})
export class ReversalRequestButton {
  readonly disabled = input(false);
  readonly requested = output<ReversalReason>();
  protected readonly reasons = REVERSAL_REASONS;
  protected readonly asking = signal(false);
  protected readonly reason = signal<ReversalReason | undefined>(undefined);

  protected reasonFrom(value: string): ReversalReason | undefined {
    return REVERSAL_REASONS.find((reason) => reason === value);
  }

  protected request(): void {
    const reason = this.reason();
    if (reason === undefined) {
      return;
    }
    this.cancel();
    this.requested.emit(reason);
  }

  protected cancel(): void {
    this.asking.set(false);
    this.reason.set(undefined);
  }
}
