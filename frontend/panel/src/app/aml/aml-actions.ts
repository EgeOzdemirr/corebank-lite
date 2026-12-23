import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ActionResult, describeActionError } from '../shared/action-error';

/** What became of an action, with the service's answer when it was done. */
export interface AmlActionResult<T> extends ActionResult {
  readonly answer?: T;
}

/** These calls have no Idempotency-Key: a second try could add a second note. */
const LOOK_BEFORE_TRYING_AGAIN = 'Reload the page to see whether it was done.';

/** Sends the decisions of AML staff to aml-monitor (ADR-0032). */
@Injectable({ providedIn: 'root' })
export class AmlActions {
  private readonly http = inject(HttpClient);

  async send<T>(url: string, body: object | null, done: string): Promise<AmlActionResult<T>> {
    try {
      const answer = await firstValueFrom(this.http.post<T>(url, body));
      return { done: true, message: done, answer };
    } catch (error: unknown) {
      return { done: false, message: describeActionError(error, LOOK_BEFORE_TRYING_AGAIN).message };
    }
  }
}
