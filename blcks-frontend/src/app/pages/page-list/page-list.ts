import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { PagesControllerService } from '../../api';
import { Translations } from '../../i18n';
import {
  pagedList,
  Paginator,
  ResourceListPage,
  ServiceEnvironmentsCell,
  serviceListTitle,
  STATUS_POLL_MS,
} from '../../shared';

/** How many services one page holds. */
const PAGE_SIZE = 25;

@Component({
  selector: 'blcks-page-list',
  imports: [RouterLink, ResourceListPage, ServiceEnvironmentsCell, Paginator],
  templateUrl: './page-list.html',
})
export class PageList {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  /** "pages services", named the way a reader knows the type. */
  protected readonly title = computed(() => serviceListTitle(this.translations, 'pages'));

  private readonly pagesControllerService = inject(PagesControllerService);

  protected readonly pages = pagedList(
    (page, pageSize) => this.pagesControllerService.listPages(page, pageSize),
    { pageSize: PAGE_SIZE, pollMs: STATUS_POLL_MS },
  );
}
