import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { describeLoadError } from '../shared/list-page';
import { BreachTable } from './breach-table';
import { CONTROL_RUNS_URL, ControlRun, EvidenceLine, NOTHING_TO_TEST } from './control';
import { ItemTable } from './item-table';
import { Outcome } from './outcome';

interface EvidenceTable {
  readonly kind: string;
  readonly lines: readonly EvidenceLine[];
}

/**
 * One run of a control (ADR-0033): what it judged by, what it found, what it could not test, and the sample an auditor
 * tests again by hand. What happened before the audit period stands apart.
 */
@Component({
  selector: 'panel-run-page',
  imports: [BreachTable, DatePipe, ItemTable, Outcome, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (run.error(); as error) {
      <h1>Control run</h1>
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (run.value(); as found) {
      <h1>{{ found.controlId }}: {{ found.startedAt | date: 'yyyy-MM-dd HH:mm:ss' }}</h1>
      <p><a [routerLink]="['/itgc-controls', found.controlId]">All runs of this control</a></p>
      <dl class="facts">
        <dt>Outcome</dt>
        <dd>
          <panel-outcome
            [outcome]="found.outcome"
            [reason]="found.unavailableReason"
            [onEmptyPopulation]="found.verdictOnEmptyPopulation"
          />
        </dd>
        <dt>Judged by</dt>
        <dd>version {{ found.controlVersion }}, {{ found.basis }}</dd>
        <dt>Audit period</dt>
        <dd>
          @if (found.period; as period) {
            from {{ period.startsOn }} (version {{ period.version }})
          } @else {
            none: the run is from before there were periods
          }
        </dd>
        <dt>Finished</dt>
        <dd>{{ found.finishedAt | date: 'yyyy-MM-dd HH:mm:ss' }}</dd>
        @if (found.population; as population) {
          <dt>Population</dt>
          <dd>{{ population.size }} items, SHA-256 of their ids {{ population.sha256 }}</dd>
        }
        <dt>Run id</dt>
        <dd>{{ found.id }}</dd>
      </dl>

      @if (found.verdictOnEmptyPopulation) {
        <p class="reason">
          This verdict was given on an empty population: nothing was tested, so it proves nothing.
          The run stays as it was recorded; today such a run gives no verdict.
        </p>
      }

      @if (found.unavailableReason === nothingToTest) {
        <p>The source was read, and held nothing in the audit period to test.</p>
      } @else if (found.unavailableTests.length > 0) {
        <h2>Tests without an answer</h2>
        <ul>
          @for (test of found.unavailableTests; track test.test) {
            <li class="reason">{{ test.test }} ({{ test.reason }})</li>
          }
        </ul>
      }

      <h2>Findings</h2>
      @if (found.findings.length > 0) {
        <panel-breach-table [breaches]="found.findings" />
      } @else if (found.outcome === 'EFFECTIVE' && !found.verdictOnEmptyPopulation) {
        <p>None.</p>
      } @else {
        <p>None among what could be tested; this is no clean result.</p>
      }

      @if (found.beforePeriod.populationSize > 0 || found.beforePeriod.findings.length > 0) {
        <h2>Before the audit period</h2>
        <p>
          {{ found.beforePeriod.populationSize }} items tested all the same; they do not count
          towards the outcome.
        </p>
        @if (found.beforePeriod.findings.length > 0) {
          <panel-breach-table [breaches]="found.beforePeriod.findings" />
        }
      }

      @if (found.sample; as sample) {
        <h2>Sample</h2>
        <p>
          Drawn with the seed <code>{{ sample.seed }}</code>: the items whose SHA-256 of "seed:id"
          is lowest.
        </p>
        <panel-item-table [items]="sample.items" />
      }

      @for (table of evidence(); track table.kind) {
        <h2>{{ table.kind }}</h2>
        <panel-item-table [items]="table.lines" />
      }
    } @else {
      <p>Loading…</p>
    }
  `,
})
export class RunPage {
  /** The route's parameter, bound by the router. */
  readonly runId = input.required<string>();
  protected readonly loadError = describeLoadError;
  protected readonly nothingToTest = NOTHING_TO_TEST;
  protected readonly run = httpResource<ControlRun>(
    () => `${CONTROL_RUNS_URL}/${encodeURIComponent(this.runId())}`,
  );
  /** The report's lines, one table for each kind in the order the control gave them. */
  protected readonly evidence = computed<EvidenceTable[]>(() => {
    const lines = this.run.hasValue() ? this.run.value().evidence : [];
    return [...new Set(lines.map((line) => line.kind))].map((kind) => ({
      kind,
      lines: lines.filter((line) => line.kind === kind),
    }));
  });
}
