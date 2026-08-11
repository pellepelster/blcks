import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { PagesControllerService, PageResponse } from '../../api';
import { Translations } from '../../i18n';
import {
  HealthColorPipe,
  HealthLabelPipe,
  load,
  ResourceListPage,
  StatusColorPipe,
  StatusLabelPipe,
} from '../../shared';

@Component({
  selector: 'blcks-page-list',
  imports: [
    RouterLink,
    ResourceListPage,
    StatusColorPipe,
    HealthColorPipe,
    StatusLabelPipe,
    HealthLabelPipe,
  ],
  templateUrl: './page-list.html',
})
export class PageList {
  private readonly pagesService = inject(PagesControllerService);
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly pages = signal<PageResponse[]>([]);

  constructor() {
    load(this.pagesService.listPages(), {
      loading: this.loading,
      error: this.loadError,
      value: this.pages,
    });
  }
}
