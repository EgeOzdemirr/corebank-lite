import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { describeLoadError } from '../shared/list-page';
import { CONTROL_RUNS_URL, ControlRunSummary, RUNS_SHOWN } from './control';
import { Outcome } from './outcome';

/** One control's latest runs, newest first (ADR-0033). */
@Component({
  selector: 'panel-control-page',
  imports: [DatePipe, Outcome, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>{{ controlId() }}</h1>
    <p><a routerLink="/itgc-controls">All controls</a></p>
    @if (latest.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (latest.value(); as list) {
      @if (list.runs.length === 0) {
        <p>This control has never run.</p>
      } @else {
        <p>The latest {{ list.runs.length }} runs, newest first.</p>
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">Started</th>
                <th scope="col">Outcome</th>
                <th scope="col">Judged by</th>
                <th scope="col" class="amount">Tested</th>
                <th scope="col" class="amount">Findings</th>
                <th scope="col" class="amount">Accepted among them</th>
                <th scope="col" class="amount">Findings before the period</th>
              </tr>
            </thead>
            <tbody>
              @for (run of list.runs; track run.id) {
                <tr>
                  <td>
                    <a [routerLink]="['/itgc-runs', run.id]">{{
                      run.startedAt | date: 'yyyy-MM-dd HH:mm:ss'
                    }}</a>
                  </td>
                  <td>
                    <panel-outcome
                      [outcome]="run.outcome"
                      [reason]="run.unavailableReason"
                      [onEmptyPopulation]="run.verdictOnEmptyPopulation"
                    />
                  </td>
                  <td>v{{ run.controlVersion }}, {{ run.basis }}</td>
                  <td class="amount">{{ run.populationSize }}</td>
                  <td class="amount">{{ run.findingCount }}</td>
                  <td class="amount">{{ run.acceptedFindingCount }}</td>
                  <td class="amount">{{ run.beforePeriod.findingCount }}</td>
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
export class ControlPage {
  /** The route's parameter, bound by the router. */
  readonly controlId = input.required<string>();
  protected readonly loadError = describeLoadError;
  protected readonly latest = httpResource<{ readonly runs: readonly ControlRunSummary[] }>(() => ({
    url: CONTROL_RUNS_URL,
    params: { control: this.controlId(), limit: RUNS_SHOWN },
  }));
}
