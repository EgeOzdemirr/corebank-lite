import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { choiceFrom } from '../shared/choice';
import { DurationPipe } from '../shared/duration.pipe';
import { describeLoadError } from '../shared/list-page';
import { FINDING_STATES, FINDINGS_URL, secondsToResolve, TrackedFinding } from './control';

/** Every control's findings with when each was opened and resolved (ADR-0033); one that came back is a line of its own. */
@Component({
  selector: 'panel-findings-page',
  imports: [DatePipe, DurationPipe, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Control findings</h1>
    <label>
      State
      <select #stateSelect (change)="showState(stateSelect.value)">
        <option value="" [selected]="stateFilter() === undefined">Every state</option>
        @for (choice of states; track choice) {
          <option [value]="choice" [selected]="choice === stateFilter()">{{ choice }}</option>
        }
      </select>
    </label>
    @if (findings.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (findings.hasValue()) {
      @if (shown().length === 0) {
        <p>No such findings.</p>
      } @else {
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">Control</th>
                <th scope="col">Finding</th>
                <th scope="col">Subject</th>
                <th scope="col">Matter</th>
                <th scope="col">State</th>
                <th scope="col">Opened</th>
                <th scope="col">Resolved</th>
                <th scope="col" class="amount">Time to resolve</th>
              </tr>
            </thead>
            <tbody>
              @for (finding of shown(); track $index) {
                <tr>
                  <td>
                    <a [routerLink]="['/itgc-controls', finding.controlId]">{{
                      finding.controlId
                    }}</a>
                  </td>
                  <td>{{ finding.code }}</td>
                  <td [title]="finding.subjectId">{{ finding.subjectName }}</td>
                  <td>{{ finding.matter }}</td>
                  <td>
                    {{ finding.state }}
                    @if (finding.riskAcceptanceId; as acceptance) {
                      ({{ acceptance }})
                    }
                    @if (finding.beforePeriod) {
                      <div>before the audit period</div>
                    }
                  </td>
                  <td>{{ finding.firstFoundAt | date: 'yyyy-MM-dd HH:mm' }}</td>
                  <td>
                    @if (finding.resolvedAt; as resolved) {
                      {{ resolved | date: 'yyyy-MM-dd HH:mm' }}
                    } @else {
                      last found {{ finding.lastFoundAt | date: 'yyyy-MM-dd HH:mm' }}
                    }
                  </td>
                  <td class="amount">
                    @if (secondsToResolve(finding); as seconds) {
                      {{ seconds | duration }}
                    } @else {
                      -
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    } @else {
      <p>Loading…</p>
    }
  `,
})
export class FindingsPage {
  /** The query parameter, bound by the router. */
  readonly state = input<string>();

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly states = FINDING_STATES;
  protected readonly loadError = describeLoadError;
  protected readonly secondsToResolve = secondsToResolve;
  protected readonly stateFilter = computed(() => choiceFrom(FINDING_STATES, this.state()));
  protected readonly findings = httpResource<{ readonly findings: readonly TrackedFinding[] }>(
    () => FINDINGS_URL,
  );
  protected readonly shown = computed(() => {
    const all = this.findings.hasValue() ? this.findings.value().findings : [];
    const state = this.stateFilter();
    return state === undefined ? all : all.filter((finding) => finding.state === state);
  });

  protected showState(state: string): Promise<boolean> {
    return this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { state: choiceFrom(FINDING_STATES, state) ?? null },
    });
  }
}
