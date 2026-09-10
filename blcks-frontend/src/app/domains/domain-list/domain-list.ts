import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DomainsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, pagedList, Paginator, ResourceListPage, StatusCell } from '../../shared';

/** How many domains one page holds. */
const PAGE_SIZE = 25;

@Component({
  selector: 'blcks-domain-list',
  imports: [RouterLink, ResourceListPage, StatusCell, HealthCell, Paginator],
  templateUrl: './domain-list.html',
})
export class DomainList {
  protected readonly t = inject(Translations).messages;

  private readonly domainsService = inject(DomainsControllerService);

  protected readonly domains = pagedList(
    (page, pageSize) => this.domainsService.listDomains(page, pageSize),
    { pageSize: PAGE_SIZE },
  );
}
