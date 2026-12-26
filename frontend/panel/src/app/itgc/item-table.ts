import { KeyValuePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { holdsAnyOf } from '../auth/staff-role';
import { StaffSession } from '../auth/staff-session';
import { DECISION_NOTES_PAGE } from '../navigation';
import { ExaminedItem } from './control';
import { decisionOf } from './decision-notes';

/** Items a control tested, with the facts it judged each by; an auditor goes from a decision to its reasons. */
@Component({
  selector: 'panel-item-table',
  imports: [KeyValuePipe, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="table-scroll">
      <table>
        <thead>
          <tr>
            <th scope="col">Item</th>
            <th scope="col">Id</th>
            <th scope="col">Facts</th>
          </tr>
        </thead>
        <tbody>
          @for (item of items(); track $index) {
            <tr>
              <td>
                {{ item.subjectName }}
                @if (opensNotes() && decisionOf(item); as decision) {
                  <div><a [routerLink]="notesPage" [queryParams]="decision">Its notes</a></div>
                }
              </td>
              <td class="iban">{{ item.subjectId }}</td>
              <td>
                <dl class="facts">
                  @for (fact of item.facts | keyvalue; track fact.key) {
                    <dt>{{ fact.key }}</dt>
                    <dd>{{ fact.value }}</dd>
                  }
                </dl>
              </td>
            </tr>
          }
        </tbody>
      </table>
    </div>
  `,
})
export class ItemTable {
  readonly items = input.required<readonly ExaminedItem[]>();

  private readonly session = inject(StaffSession);
  protected readonly decisionOf = decisionOf;
  protected readonly notesPage = `/${DECISION_NOTES_PAGE.path}`;
  protected readonly opensNotes = computed(() =>
    holdsAnyOf(this.session.roles(), DECISION_NOTES_PAGE.roles),
  );
}
