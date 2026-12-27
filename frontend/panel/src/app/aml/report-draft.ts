import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';
import { describeLoadError } from '../shared/list-page';
import { AlertFacts } from './alert-facts';
import { CASES_URL, ReportDraft } from './aml-case';
import { AmlStaff } from './aml-staff';
import { AmlViews } from './aml-views';
import { PartyTable } from './party-table';

/** The draft of a suspicious transaction report, parties masked (ADR-0032). It is simulated and goes nowhere. */
@Component({
  selector: 'panel-report-draft',
  imports: [AlertFacts, DatePipe, PartyTable],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (draft.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (draft.value(); as report) {
      <p class="notice failed">{{ report.notice }}</p>
      <p>
        {{ report.status }} · {{ report.reasonCode }} · activity from
        {{ report.activityFrom | date: 'yyyy-MM-dd HH:mm' }} to
        {{ report.activityUntil | date: 'yyyy-MM-dd HH:mm' }} · drafted by
        {{ staff.label(report.draftedBy) }}
        @if (report.approvedBy) {
          · approved by {{ staff.label(report.approvedBy) }}
        }
      </p>
      @for (alert of report.alerts; track alert.summary.alertId) {
        <h3 class="iban">Alert {{ alert.summary.alertId }}</h3>
        <panel-alert-facts [alert]="alert" />
        <panel-party-table [parties]="alert.parties" />
      }
    } @else {
      <p>Loading…</p>
    }
  `,
})
export class ReportDraftView {
  readonly caseId = input.required<string>();
  protected readonly staff = inject(AmlStaff);
  protected readonly loadError = describeLoadError;
  private readonly views = inject(AmlViews);
  protected readonly draft = httpResource<ReportDraft>(() =>
    this.views.one(`${CASES_URL}/${this.caseId()}/report-draft`),
  );
}
