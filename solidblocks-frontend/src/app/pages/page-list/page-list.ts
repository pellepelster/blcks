import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { PagesControllerService, PageResponse } from '../../api';
import {
  countSubtitle,
  HealthColorPipe,
  load,
  ResourceListPage,
  StatusColorPipe,
} from '../../shared';

@Component({
  selector: 'blcks-page-list',
  imports: [RouterLink, ResourceListPage, StatusColorPipe, HealthColorPipe],
  templateUrl: './page-list.html',
})
export class PageList {
  private readonly pagesService = inject(PagesControllerService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly pages = signal<PageResponse[]>([]);

  protected readonly subtitle = computed(() =>
    this.loading() || this.loadError()
      ? 'page services'
      : countSubtitle(this.pages().length, 'page service', 'page services'),
  );

  constructor() {
    load(this.pagesService.listPages(), {
      loading: this.loading,
      error: this.loadError,
      value: this.pages,
    });
  }
}
