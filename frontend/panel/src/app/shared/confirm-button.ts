import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';

/** A button that asks once more before it acts: decisions on money are not undone by a second click. */
@Component({
  selector: 'panel-confirm-button',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (asking()) {
      <span class="confirm">
        {{ question() }}
        <button type="button" [disabled]="disabled()" (click)="confirm()">
          Yes, {{ label().toLowerCase() }}
        </button>
        <button type="button" (click)="asking.set(false)">Cancel</button>
      </span>
    } @else {
      <button type="button" [disabled]="disabled()" (click)="asking.set(true)">
        {{ label() }}
      </button>
    }
  `,
})
export class ConfirmButton {
  readonly label = input.required<string>();
  readonly question = input.required<string>();
  readonly disabled = input(false);
  readonly confirmed = output<void>();
  protected readonly asking = signal(false);

  protected confirm(): void {
    this.asking.set(false);
    this.confirmed.emit();
  }
}
