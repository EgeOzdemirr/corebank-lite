import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ActionResult, describeActionError } from './action-error';

/** What became of an action, with the service's answer when it was done. */
export interface AnsweredAction<T> extends ActionResult {
  readonly answer?: T;
}

/** These calls have no Idempotency-Key: a second try could do it twice. */
const LOOK_BEFORE_TRYING_AGAIN = 'Reload the page to see whether it was done.';

/** Sends the decisions of staff on alerts, cases and access (ADR-0032, ADR-0033). */
@Injectable({ providedIn: 'root' })
export class StaffActions {
  private readonly http = inject(HttpClient);

  async send<T>(url: string, body: object | null, done: string): Promise<AnsweredAction<T>> {
    try {
      const answer = await firstValueFrom(this.http.post<T>(url, body));
      return { done: true, message: done, answer };
    } catch (error: unknown) {
      return { done: false, message: describeActionError(error, LOOK_BEFORE_TRYING_AGAIN).message };
    }
  }

  /** Saves a file the service hands out. A link could not do it: a link carries no access token. */
  async save(
    url: string,
    fileName: string,
    params: Record<string, string> = {},
  ): Promise<ActionResult> {
    try {
      const file = await firstValueFrom(this.http.get(url, { params, responseType: 'blob' }));
      saveAs(file, fileName);
      return { done: true, message: `${fileName} downloaded.` };
    } catch (error: unknown) {
      return {
        done: false,
        message: describeActionError(await readable(error), 'Try again.').message,
      };
    }
  }
}

function saveAs(file: Blob, fileName: string): void {
  const address = URL.createObjectURL(file);
  const link = document.createElement('a');
  link.href = address;
  link.download = fileName;
  link.click();
  URL.revokeObjectURL(address);
}

/** The error with its problem details as an object: a request for a file gets even those as a file. */
async function readable(error: unknown): Promise<unknown> {
  if (!(error instanceof HttpErrorResponse) || !(error.error instanceof Blob)) {
    return error;
  }
  const { status, statusText, headers } = error;
  return new HttpErrorResponse({
    status,
    statusText,
    headers,
    error: parsed(await error.error.text()),
  });
}

function parsed(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return text;
  }
}
