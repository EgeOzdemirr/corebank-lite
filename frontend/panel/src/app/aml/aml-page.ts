import { PAGE_SIZE } from '../shared/list-page';

export const AML_URL = '/api/v1/aml';

/** One page of a list, as aml-monitor's PageResponse. */
export interface AmlPage<T> {
  readonly items: readonly T[];
  readonly page: number;
  readonly size: number;
  readonly totalItems: number;
}

/** The query parameters of one page of a list. */
export function listParams(page: number, status?: string): Record<string, string | number> {
  const params: Record<string, string | number> = { page, size: PAGE_SIZE };
  if (status !== undefined) {
    params['status'] = status;
  }
  return params;
}
