import { HttpErrorResponse } from '@angular/common/http';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describeLoadError, pageCount, pageNumberFrom } from './list-page';
import { formatMoney } from './money';
import { Pager } from './pager';

describe('list paging', () => {
  it.each([
    [undefined, 0],
    ['0', 0],
    ['7', 7],
    ['-1', 0],
    ['2.5', 0],
    ['abc', 0],
    ['99999999', 0],
  ])('reads page %j as %i', (raw, page) => {
    expect(pageNumberFrom(raw)).toBe(page);
  });

  it('counts at least one page, also for an empty list', () => {
    expect(pageCount(0, 20)).toBe(1);
    expect(pageCount(20, 20)).toBe(1);
    expect(pageCount(21, 20)).toBe(2);
  });

  it.each([
    [
      new HttpErrorResponse({ status: 0 }),
      'The gateway could not be reached. Try again in a moment.',
    ],
    [new HttpErrorResponse({ status: 403 }), 'Your roles do not allow this list.'],
    [new HttpErrorResponse({ status: 429 }), 'Too many requests. Try again in a moment.'],
    [
      new HttpErrorResponse({ status: 500, error: { detail: 'TR33 9999 ...' } }),
      'The list could not be loaded (HTTP 500).',
    ],
    [new Error('boom'), 'The list could not be loaded.'],
  ])('explains a failed load without its body', (error, message) => {
    expect(describeLoadError(error)).toBe(message);
  });
});

describe('formatMoney', () => {
  it.each([
    ['0.00', '0.00 TRY'],
    ['999.99', '999.99 TRY'],
    ['1500.00', '1,500.00 TRY'],
    ['-1234567.05', '-1,234,567.05 TRY'],
    ['12345678901234567890.01', '12,345,678,901,234,567,890.01 TRY'],
  ])('shows %s exactly, grouped by thousands', (amount, shown) => {
    expect(formatMoney({ amount, currency: 'TRY' })).toBe(shown);
  });
});

@Component({
  imports: [Pager],
  template: `<panel-pager [page]="page" [size]="20" [total]="total" />`,
})
class PagerHost {
  page = 0;
  total = 0;
}

describe('Pager', () => {
  async function render(page: number, total: number): Promise<HTMLElement> {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(PagerHost);
    fixture.componentInstance.page = page;
    fixture.componentInstance.total = total;
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  it('offers no links for a single page', async () => {
    const pager = await render(0, 3);

    expect(pager.querySelectorAll('a')).toHaveLength(0);
    expect(pager.textContent).toContain('Page 1 of 1 (3 in all)');
  });

  it('links to the neighbouring pages', async () => {
    const pager = await render(1, 45);

    const links = [...pager.querySelectorAll('a')].map((link) => [
      link.textContent,
      link.getAttribute('href'),
    ]);
    expect(links).toEqual([
      ['Previous', '/?page=0'],
      ['Next', '/?page=2'],
    ]);
    expect(pager.textContent).toContain('Page 2 of 3 (45 in all)');
  });
});
