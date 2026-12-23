import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { MoneyPipe } from '../shared/money.pipe';
import { Alert } from './alert';

/** What explains an alert (ADR-0028): its rule's version, the facts the rule computed, and what a name matched. */
@Component({
  selector: 'panel-alert-facts',
  imports: [DatePipe, MoneyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dl class="facts">
      <dt>Rule</dt>
      <dd>{{ alert().summary.ruleId }}, version {{ alert().summary.ruleVersion }}</dd>
      <dt>Digest of its parameters</dt>
      <dd class="iban">{{ alert().parameterDigest }}</dd>
      <dt>Activity</dt>
      <dd>
        {{ alert().windowFrom | date: 'yyyy-MM-dd HH:mm' }} to
        {{ alert().windowUntil | date: 'yyyy-MM-dd HH:mm' }}
      </dd>
      <dt>Transfers</dt>
      <dd>{{ alert().summary.transferCount }}, {{ alert().summary.totalAmount | money }} in all</dd>
      <dt>Threshold</dt>
      <dd>{{ alert().thresholdAmount | money }}</dd>
      <dt>Score</dt>
      <dd>{{ alert().summary.score }}</dd>
      @if (alert().sanctionsMatch; as match) {
        <dt>Listed entry</dt>
        <dd>
          {{ match.listSource }} {{ match.listEntryId }}, similarity {{ match.similarity }}, list
          version {{ match.listVersionId }}
        </dd>
      }
      <dt>Triggering events</dt>
      <dd>
        <ul>
          @for (eventId of alert().triggeringEventIds; track eventId) {
            <li class="iban">{{ eventId }}</li>
          }
        </ul>
      </dd>
    </dl>
  `,
})
export class AlertFacts {
  readonly alert = input.required<Alert>();
}
