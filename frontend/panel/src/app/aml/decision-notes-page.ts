import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { ActionResult } from '../shared/action-error';
import { ActionNotice } from '../shared/action-notice';
import { choiceFrom } from '../shared/choice';
import { ALERTS_URL } from './alert';
import { StaffActions } from '../shared/staff-actions';
import { CaseNotes, CASES_URL } from './aml-case';

const DECISIONS = ['case', 'alert'] as const;
type Decision = (typeof DECISIONS)[number];

/** The only reason aml-monitor accepts from an auditor (ADR-0032). */
const REASON = 'AUDIT_SAMPLING';
const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;

interface OpenedNote {
  readonly step?: number;
  readonly note: string;
}

/**
 * The reasons of a sampled decision for an auditor (ADR-0032): the notes of a case, or the note of a dismissed alert.
 * The address names the decision and nothing opens until the auditor says so, because every opening is on record. The
 * parties are never opened here, and the notes live in this page only: they are gone with another decision or page.
 */
@Component({
  selector: 'panel-decision-notes-page',
  imports: [ActionNotice],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Decision notes</h1>
    <p>
      The reasons the monitoring's staff wrote for a decision in your sample. Each opening is
      recorded with your id and the reason {{ reason }}.
    </p>
    <form
      class="filters"
      (submit)="$event.preventDefault(); choose(decisionSelect.value, idInput.value)"
    >
      <label>
        Decision
        <select #decisionSelect>
          <option value="case" [selected]="decision() !== 'alert'">Case</option>
          <option value="alert" [selected]="decision() === 'alert'">Dismissed alert</option>
        </select>
      </label>
      <label>
        Id
        <input #idInput size="38" autocomplete="off" [value]="subject()" />
      </label>
      <button type="submit">Choose</button>
      @if (malformed()) {
        <span role="alert">An id is a UUID, as a sample or the audit trail shows it.</span>
      }
    </form>
    @if (chosen(); as target) {
      <h2>{{ target.decision === 'alert' ? 'Dismissed alert' : 'Case' }}</h2>
      <p class="iban">{{ target.id }}</p>
      <panel-action-notice [result]="lastResult()" />
      @if (notes(); as opened) {
        @for (note of opened; track $index) {
          @if (note.step) {
            <h3>Step {{ note.step }}</h3>
          }
          <blockquote class="note">{{ note.note }}</blockquote>
        } @empty {
          <p>Nobody wrote a note.</p>
        }
      } @else {
        <button type="button" [disabled]="opening()" (click)="open()">Open for {{ reason }}</button>
      }
    }
  `,
})
export class DecisionNotesPage {
  /** The query parameters, bound by the router: the id of a case or of an alert. */
  readonly case = input<string>();
  readonly alert = input<string>();

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly actions = inject(StaffActions);

  protected readonly reason = REASON;
  protected readonly decision = computed<Decision>(() =>
    this.case() === undefined && this.alert() !== undefined ? 'alert' : 'case',
  );
  protected readonly subject = computed(() => this.case() ?? this.alert() ?? '');
  protected readonly chosen = computed(() =>
    UUID.test(this.subject()) ? { decision: this.decision(), id: this.subject() } : undefined,
  );
  protected readonly opening = signal(false);
  protected readonly malformed = signal(false);
  // Another decision in the same page starts with nothing opened.
  protected readonly notes = linkedSignal<string, readonly OpenedNote[] | undefined>({
    source: this.subject,
    computation: () => undefined,
  });
  protected readonly lastResult = linkedSignal<string, ActionResult | undefined>({
    source: this.subject,
    computation: () => undefined,
  });

  protected choose(decision: string, id: string): Promise<boolean> | undefined {
    const trimmed = id.trim();
    this.malformed.set(!UUID.test(trimmed));
    if (this.malformed()) {
      return undefined;
    }
    const parameter = choiceFrom(DECISIONS, decision) ?? 'case';
    return this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { [parameter]: trimmed },
    });
  }

  protected async open(): Promise<void> {
    const target = this.chosen();
    if (target === undefined) {
      return;
    }
    this.opening.set(true);
    try {
      const { result, notes } =
        target.decision === 'case'
          ? await this.openCase(target.id)
          : await this.openAlert(target.id);
      if (this.chosen()?.id === target.id) {
        this.notes.set(notes);
        this.lastResult.set(result);
      }
    } finally {
      this.opening.set(false);
    }
  }

  private async openCase(id: string) {
    const result = await this.actions.send<CaseNotes>(
      `${CASES_URL}/${id}/note-reveals`,
      { reasonCode: REASON },
      'Notes opened; the opening is on record.',
    );
    return { result, notes: result.answer?.notes };
  }

  private async openAlert(id: string) {
    const result = await this.actions.send<{ readonly note: string }>(
      `${ALERTS_URL}/${id}/dismissal-note-reveals`,
      { reasonCode: REASON },
      'Note opened; the opening is on record.',
    );
    return { result, notes: result.answer && [{ note: result.answer.note }] };
  }
}
