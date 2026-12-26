import { KeyValuePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { ExaminedItem } from './control';

/** Items a control tested, with the facts it judged each by. */
@Component({
  selector: 'panel-item-table',
  imports: [KeyValuePipe],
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
              <td>{{ item.subjectName }}</td>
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
}
