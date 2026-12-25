import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { FoundBreach } from './control';

/** The breaches a run found, each with the risk acceptance that covered it then. */
@Component({
  selector: 'panel-breach-table',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="table-scroll">
      <table>
        <thead>
          <tr>
            <th scope="col">Finding</th>
            <th scope="col">Subject</th>
            <th scope="col">Matter</th>
            <th scope="col">Risk acceptance</th>
          </tr>
        </thead>
        <tbody>
          @for (breach of breaches(); track $index) {
            <tr>
              <td>{{ breach.code }}</td>
              <td [title]="breach.subjectId">{{ breach.subjectName }}</td>
              <td>{{ breach.matter }}</td>
              <td>{{ breach.riskAcceptanceId ?? 'none' }}</td>
            </tr>
          }
        </tbody>
      </table>
    </div>
  `,
})
export class BreachTable {
  readonly breaches = input.required<readonly FoundBreach[]>();
}
