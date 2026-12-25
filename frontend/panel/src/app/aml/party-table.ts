import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { missingPartiesText, REVEAL_REASONS, TransferParties } from './alert';
import { ReasonForm, ReasonFormValues } from '../shared/reason-form';

/** Opens the parties of one transfer for a reason; true when they were opened. */
export type OpenParties = (transferId: string, reason: string) => Promise<boolean>;

/**
 * The transfers of an alert with their parties: masked, or in full once they were opened for a reason (ADR-0030), or
 * why there are none.
 */
@Component({
  selector: 'panel-party-table',
  imports: [ReasonForm],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="table-scroll">
      <table>
        <thead>
          <tr>
            <th scope="col">Transfer</th>
            <th scope="col">From</th>
            <th scope="col">To</th>
            <th scope="col">Beneficiary</th>
            @if (open()) {
              <th scope="col">In full</th>
            }
          </tr>
        </thead>
        <tbody>
          @for (transfer of parties(); track transfer.transferId) {
            <tr>
              <td class="iban">{{ transfer.transferId }}</td>
              @if (missingText(transfer.state); as reason) {
                <td [attr.colspan]="open() ? 4 : 3">{{ reason }}</td>
              } @else {
                @let shown = opened()[transfer.transferId] ?? transfer;
                <td class="iban">{{ shown.sourceIban }}</td>
                <td class="iban">{{ shown.targetIban }}</td>
                <td>{{ shown.beneficiaryName }}</td>
                @if (open(); as openParties) {
                  <td>
                    @if (opened()[transfer.transferId]) {
                      Opened and recorded
                    } @else {
                      <panel-reason-form
                        label="Open"
                        hint="The opening is recorded with your id and the reason."
                        [reasons]="reasons"
                        [action]="opening(openParties, transfer.transferId)"
                      />
                    }
                  </td>
                }
              }
            </tr>
          }
        </tbody>
      </table>
    </div>
  `,
})
export class PartyTable {
  readonly parties = input.required<readonly TransferParties[]>();
  /** What was opened so far, by transfer. */
  readonly opened = input<Readonly<Record<string, TransferParties>>>({});
  /** Left out where nobody may open parties. */
  readonly open = input<OpenParties>();
  protected readonly reasons = REVEAL_REASONS;
  protected readonly missingText = missingPartiesText;

  protected opening(
    open: OpenParties,
    transferId: string,
  ): (values: ReasonFormValues) => Promise<boolean> {
    return ({ reason }) => open(transferId, reason);
  }
}
