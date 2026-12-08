import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { pageCount } from './list-page';

/** Previous and next links that change only the page in the address, keeping the list's other filters. */
@Component({
  selector: 'panel-pager',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <nav class="pager" aria-label="Pages">
      @if (page() > 0) {
        <a routerLink="." [queryParams]="{ page: page() - 1 }" queryParamsHandling="merge"
          >Previous</a
        >
      }
      <span>Page {{ page() + 1 }} of {{ pages() }} ({{ total() }} in all)</span>
      @if (page() + 1 < pages()) {
        <a routerLink="." [queryParams]="{ page: page() + 1 }" queryParamsHandling="merge">Next</a>
      }
    </nav>
  `,
})
export class Pager {
  readonly page = input.required<number>();
  readonly size = input.required<number>();
  readonly total = input.required<number>();
  protected readonly pages = computed(() => pageCount(this.total(), this.size()));
}
