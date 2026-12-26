import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';

/** As aml-monitor's JustificationNote. */
const DEFAULT_LIMITS: NoteLimits = { minLength: 20, maxLength: 1000 };
const WHOLE_NUMBER = /^[1-9]\d{0,3}$/;

/** How long a note is, as the service that takes it checks. */
export interface NoteLimits {
  readonly minLength: number;
  readonly maxLength: number;
}

export interface ReasonFormValues {
  readonly reason: string;
  readonly note: string;
  readonly days: number;
}

/**
 * Asks for a reason code, a note or both before an action, and stays open with what was typed until the service has
 * accepted it. The note's field is not checked for spelling: some browsers send what they check to their maker.
 */
@Component({
  selector: 'panel-reason-form',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (asking()) {
      <form class="reason-form" (submit)="$event.preventDefault(); submit()">
        @if (hint(); as text) {
          <p>{{ text }}</p>
        }
        @if (reasons().length > 0) {
          <label>
            Reason
            <select #reasonSelect (change)="reason.set(reasonSelect.value)">
              <option value="" [selected]="reason() === ''" disabled>Choose…</option>
              @for (choice of reasons(); track choice) {
                <option [value]="choice" [selected]="reason() === choice">
                  {{ outcomes()[choice] ? outcomes()[choice] + ': ' + choice : choice }}
                </option>
              }
            </select>
          </label>
        }
        @if (withDays()) {
          <label>
            Valid for (days)
            <input
              #daysInput
              inputmode="numeric"
              [value]="days()"
              (input)="days.set(daysInput.value)"
            />
          </label>
        }
        @if (withNote()) {
          <label>
            Note ({{ noteLimits().minLength }} to {{ noteLimits().maxLength }} characters; no IBAN,
            no TCKN)
            <textarea
              #noteInput
              rows="4"
              spellcheck="false"
              autocomplete="off"
              [maxLength]="noteLimits().maxLength"
              [value]="note()"
              (input)="note.set(noteInput.value)"
            ></textarea>
          </label>
        }
        <button type="submit" [disabled]="!complete() || sending()">{{ label() }}</button>
        <button type="button" [disabled]="sending()" (click)="close()">Cancel</button>
      </form>
    } @else {
      <button type="button" [disabled]="disabled()" (click)="asking.set(true)">
        {{ label() }}…
      </button>
    }
  `,
})
export class ReasonForm {
  readonly label = input.required<string>();
  readonly hint = input<string>();
  readonly reasons = input<readonly string[]>([]);
  /** What a reason leads to, by reason; shown in front of it. */
  readonly outcomes = input<Readonly<Record<string, string>>>({});
  readonly withNote = input(false);
  readonly noteLimits = input<NoteLimits>(DEFAULT_LIMITS);
  readonly withDays = input(false);
  readonly disabled = input(false);
  /** Sends the values and says whether they were accepted. */
  readonly action = input.required<(values: ReasonFormValues) => Promise<boolean>>();

  protected readonly asking = signal(false);
  protected readonly sending = signal(false);
  protected readonly reason = signal('');
  protected readonly note = signal('');
  protected readonly days = signal('');
  protected readonly complete = computed(
    () =>
      (this.reasons().length === 0 || this.reason() !== '') &&
      (!this.withNote() || this.note().trim().length >= this.noteLimits().minLength) &&
      (!this.withDays() || WHOLE_NUMBER.test(this.days())),
  );

  protected async submit(): Promise<void> {
    if (!this.complete() || this.sending()) {
      return;
    }
    this.sending.set(true);
    try {
      const accepted = await this.action()({
        reason: this.reason(),
        note: this.note().trim(),
        days: Number(this.days()),
      });
      if (accepted) {
        this.close();
      }
    } finally {
      this.sending.set(false);
    }
  }

  protected close(): void {
    this.asking.set(false);
    this.reason.set('');
    this.note.set('');
    this.days.set('');
  }
}
