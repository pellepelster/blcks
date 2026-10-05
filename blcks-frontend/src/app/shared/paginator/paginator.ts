import { Component, computed, inject, input, output } from '@angular/core';

import { Translations } from '../../i18n';

const WINDOW_SIZE = 5;

@Component({
  selector: 'blcks-paginator',
  templateUrl: './paginator.html',
})
export class Paginator {
  protected readonly t = inject(Translations).messages;
  readonly page = input.required<number>();
  readonly pageSize = input.required<number>();
  readonly total = input.required<number>();

  readonly pageChange = output<number>();

  protected readonly totalPages = computed(() =>
    Math.max(1, Math.ceil(this.total() / this.pageSize())),
  );

  protected readonly pages = computed(() => {
    const totalPages = this.totalPages();
    const start = Math.max(0, Math.min(this.page() - 2, totalPages - WINDOW_SIZE));
    return Array.from({ length: Math.min(WINDOW_SIZE, totalPages) }, (_, i) => start + i);
  });

  protected select(page: number): void {
    if (page !== this.page() && page >= 0 && page < this.totalPages()) {
      this.pageChange.emit(page);
    }
  }
}
