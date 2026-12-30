import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { DurationPipe } from '../shared/duration.pipe';
import { describeLoadError } from '../shared/list-page';
import { ControlOverview, CONTROLS_URL } from './control';
import { Outcome } from './outcome';

/** The controls in operation (ADR-0033): what each found last, and whether it ran throughout the audit period. */
@Component({
  selector: 'panel-controls-page',
  imports: [DatePipe, DurationPipe, Outcome, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Controls</h1>
    @if (overview.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (overview.value(); as found) {
      <p>
        Audit period from <strong>{{ found.period.startsOn }}</strong> (version
        {{ found.period.version }}): {{ found.period.rationale }}
      </p>
      <p>
        Runs are counted from the period's start, or from a control's first run if that came later.
        A missed run was due and did not start; a run without a verdict could not read its source or
        answer one of its tests, or had nothing to test.
      </p>
      <div class="table-scroll">
        <table>
          <thead>
            <tr>
              <th scope="col">Control</th>
              <th scope="col">Latest outcome</th>
              <th scope="col" class="amount">Findings not accepted</th>
              <th scope="col">Counted from</th>
              <th scope="col" class="amount">Expected every</th>
              <th scope="col" class="amount">Runs</th>
              <th scope="col" class="amount">Without a verdict</th>
              <th scope="col" class="amount">Missed</th>
              <th scope="col" class="amount">Longest pause</th>
              <th scope="col" class="amount">Longest without a verdict</th>
            </tr>
          </thead>
          <tbody>
            @for (control of found.controls; track control.controlId) {
              <tr>
                <td>
                  <a [routerLink]="['/itgc-controls', control.controlId]">{{
                    control.controlId
                  }}</a>
                  <div>{{ control.title }}</div>
                </td>
                @if (control.latestRun; as run) {
                  <td>
                    <a [routerLink]="['/itgc-runs', run.id]"
                      ><panel-outcome
                        [outcome]="run.outcome"
                        [reason]="run.unavailableReason"
                        [onEmptyPopulation]="run.verdictOnEmptyPopulation"
                    /></a>
                    <div>{{ run.finishedAt | date: 'yyyy-MM-dd HH:mm' }}</div>
                  </td>
                  <td class="amount">
                    @if (run.outcome === 'SOURCE_UNAVAILABLE') {
                      not known
                    } @else {
                      {{ run.findingCount - run.acceptedFindingCount }}
                    }
                  </td>
                } @else {
                  <td class="reason">never run</td>
                  <td class="amount">-</td>
                }
                @if (control.continuity; as continuity) {
                  <td>{{ continuity.observedFrom | date: 'yyyy-MM-dd HH:mm' }}</td>
                  <td class="amount">{{ control.expectedIntervalSeconds | duration }}</td>
                  <td class="amount">
                    {{ continuity.runs }}
                    @if (continuity.verdictsOnEmptyPopulation > 0) {
                      <div class="reason">
                        {{ continuity.verdictsOnEmptyPopulation }} EFFECTIVE on an empty population
                      </div>
                    }
                  </td>
                  <td class="amount">
                    {{ continuity.runsWithoutVerdict }}
                    @if (continuity.runsWithNothingToTest > 0) {
                      <div>{{ continuity.runsWithNothingToTest }} with nothing to test</div>
                    }
                  </td>
                  <td class="amount" [class.reason]="continuity.missedRuns > 0">
                    {{ continuity.missedRuns }}
                  </td>
                  <td
                    class="amount"
                    [title]="continuity.longestPause.from + ' to ' + continuity.longestPause.to"
                  >
                    {{ continuity.longestPause.seconds | duration }}
                  </td>
                  <td
                    class="amount"
                    [title]="
                      continuity.longestWithoutVerdict.from +
                      ' to ' +
                      continuity.longestWithoutVerdict.to
                    "
                  >
                    {{ continuity.longestWithoutVerdict.seconds | duration }}
                  </td>
                } @else {
                  <td>-</td>
                  <td class="amount">{{ control.expectedIntervalSeconds | duration }}</td>
                  <td class="amount">0</td>
                  <td class="amount">-</td>
                  <td class="amount">-</td>
                  <td class="amount">-</td>
                  <td class="amount">-</td>
                }
              </tr>
            }
          </tbody>
        </table>
      </div>
    } @else {
      <p>Loading…</p>
    }
  `,
})
export class ControlsPage {
  protected readonly loadError = describeLoadError;
  protected readonly overview = httpResource<ControlOverview>(() => CONTROLS_URL);
}
