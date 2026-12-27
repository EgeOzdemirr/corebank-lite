import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { choiceFrom } from '../shared/choice';
import { describeLoadError, pageNumberFrom, restartListWith } from '../shared/list-page';
import { Pager } from '../shared/pager';
import { shortId } from '../shared/short-id';
import { ViewReasonChoice } from '../shared/view-reason';
import { AmlCase, CASE_STATUSES, CASES_URL } from './aml-case';
import { AmlPage } from './aml-page';
import { AmlStaff } from './aml-staff';
import { AML_VIEW_REASONS, AmlViews } from './aml-views';

/**
 * Cases by status (ADR-0032), the oldest first. It opens with the reader's own queue: closures that wait for approval
 * for a supervisor, cases nobody has taken for an analyst.
 */
@Component({
  selector: 'panel-cases-page',
  imports: [DatePipe, Pager, RouterLink, ViewReasonChoice],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Cases</h1>
    <panel-view-reason label="List the cases" [reasons]="viewReasons" [(reason)]="views.reason" />
    <label>
      Status
      <select #statusSelect (change)="showStatus(statusSelect.value)">
        @for (choice of statuses; track choice) {
          <option [value]="choice" [selected]="choice === statusFilter()">{{ choice }}</option>
        }
      </select>
    </label>
    @if (cases.error(); as error) {
      <p role="alert">{{ loadError(error) }}</p>
    } @else if (cases.value(); as list) {
      @if (list.items.length === 0) {
        <p>No cases on this page.</p>
      } @else {
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">Opened</th>
                <th scope="col">Case</th>
                <th scope="col">Customer</th>
                <th scope="col">Assigned to</th>
                <th scope="col">Proposed outcome</th>
                <th scope="col">Waiting since</th>
              </tr>
            </thead>
            <tbody>
              @for (found of list.items; track found.caseId) {
                <tr>
                  <td>{{ found.openedAt | date: 'yyyy-MM-dd HH:mm' }}</td>
                  <td class="iban">
                    <a [routerLink]="['/aml-cases', found.caseId]" [title]="found.caseId">{{
                      shortId(found.caseId)
                    }}</a>
                  </td>
                  <td class="iban" [title]="found.customerId ?? ''">
                    {{ found.customerId ? shortId(found.customerId) : 'not known yet' }}
                  </td>
                  <td>{{ staff.label(found.assignedTo) }}</td>
                  <td>{{ found.closure?.outcome ?? '-' }}</td>
                  <td>{{ (found.closure?.proposedAt | date: 'yyyy-MM-dd HH:mm') ?? '-' }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
      <panel-pager [page]="list.page" [size]="list.size" [total]="list.totalItems" />
    } @else if (views.reason()) {
      <p>Loading…</p>
    }
  `,
})
export class CasesPage {
  /** The query parameters, bound by the router. */
  readonly page = input<string>();
  readonly status = input<string>();

  protected readonly views = inject(AmlViews);
  protected readonly viewReasons = AML_VIEW_REASONS;
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  protected readonly staff = inject(AmlStaff);

  protected readonly statuses = CASE_STATUSES;
  protected readonly shortId = shortId;
  protected readonly loadError = describeLoadError;
  protected readonly statusFilter = computed(
    () =>
      choiceFrom(CASE_STATUSES, this.status()) ??
      (this.staff.isSupervisor() ? 'PENDING_CLOSURE' : 'OPEN'),
  );
  protected readonly cases = httpResource<AmlPage<AmlCase>>(() =>
    this.views.list(CASES_URL, pageNumberFrom(this.page()), this.statusFilter()),
  );

  constructor() {
    this.views.startVisit();
  }

  protected showStatus(status: string): Promise<boolean> {
    return restartListWith(this.router, this.route, { status });
  }
}
