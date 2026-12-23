import { HttpResourceRequest } from '@angular/common/http';
import { PAGE_SIZE } from '../shared/list-page';

export const AML_URL = '/api/v1/aml';

/** Characters of an id shown where the whole one would crowd a table; the whole id is in the title. */
const SHORT_ID_LENGTH = 8;

/** One page of a list, as aml-monitor's PageResponse. */
export interface AmlPage<T> {
  readonly items: readonly T[];
  readonly page: number;
  readonly size: number;
  readonly totalItems: number;
}

export function shortId(id: string): string {
  return id.slice(0, SHORT_ID_LENGTH);
}

export function amlListRequest(url: string, page: number, status?: string): HttpResourceRequest {
  const params: Record<string, string | number> = { page, size: PAGE_SIZE };
  if (status !== undefined) {
    params['status'] = status;
  }
  return { url, params };
}

/** The choice an address or a select names; anything else is no choice. */
export function choiceFrom<T extends string>(
  choices: readonly T[],
  raw: string | undefined,
): T | undefined {
  return choices.find((choice) => choice === raw);
}
