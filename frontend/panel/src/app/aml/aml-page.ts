import { HttpResourceRequest } from '@angular/common/http';
import { PAGE_SIZE } from '../shared/list-page';

export const AML_URL = '/api/v1/aml';

/** One page of a list, as aml-monitor's PageResponse. */
export interface AmlPage<T> {
  readonly items: readonly T[];
  readonly page: number;
  readonly size: number;
  readonly totalItems: number;
}

export function amlListRequest(url: string, page: number, status?: string): HttpResourceRequest {
  const params: Record<string, string | number> = { page, size: PAGE_SIZE };
  if (status !== undefined) {
    params['status'] = status;
  }
  return { url, params };
}
