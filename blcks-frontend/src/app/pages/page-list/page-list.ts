import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { PagesControllerService, PageResponse } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, loaded, ResourceListPage, StatusCell } from '../../shared';

@Component({
  selector: 'blcks-page-list',
  imports: [RouterLink, ResourceListPage, StatusCell, HealthCell],
  templateUrl: './page-list.html',
})
export class PageList {
  protected readonly t = inject(Translations).messages;

  protected readonly pages = loaded<PageResponse[]>(inject(PagesControllerService).listPages(), []);
}
