import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { PagesControllerService, PageListResponse } from '../../api';
import { Translations } from '../../i18n';
import { ResourceListPage, ServiceEnvironmentsCell, loaded, serviceListTitle } from '../../shared';

@Component({
  selector: 'blcks-page-list',
  imports: [RouterLink, ResourceListPage, ServiceEnvironmentsCell],
  templateUrl: './page-list.html',
})
export class PageList {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  /** "pages services", named the way a reader knows the type. */
  protected readonly title = computed(() => serviceListTitle(this.translations, 'pages'));

  protected readonly pages = loaded<PageListResponse[]>(
    inject(PagesControllerService).listPages(),
    [],
  );
}
