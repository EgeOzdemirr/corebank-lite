import { Injectable } from '@angular/core';

/**
 * One Idempotency-Key per action the person asked for (ADR-0006). Trying the same action again after an unknown
 * outcome (no answer, a 5xx, a request still running) sends the same key, so the service answers with the first
 * result instead of acting twice; once the service has given a definite answer, the next attempt is a new action.
 */
@Injectable({ providedIn: 'root' })
export class IdempotencyKeys {
  private readonly keys = new Map<string, string>();

  keyFor(action: string): string {
    const existing = this.keys.get(action);
    if (existing !== undefined) {
      return existing;
    }
    const key = crypto.randomUUID();
    this.keys.set(action, key);
    return key;
  }

  /** The service answered for good: a later attempt is a new action with a new key. */
  settle(action: string): void {
    this.keys.delete(action);
  }
}
