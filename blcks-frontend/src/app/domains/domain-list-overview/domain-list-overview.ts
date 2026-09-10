import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DomainsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, pagedList, ResourceListSection, StatusCell } from '../../shared';

/** How many rows the overview shows before the full list takes over. */
const OVERVIEW_SIZE = 5;

/**
 * Embeddable read-only domains overview: the shared {@link ResourceListSection} shell
 * - a labeled hairline rule with count and the add action, then the card table.
 * Router links are absolute, so any view can host it; management lives in the domain
 * view.
 */
@Component({
  selector: 'blcks-domain-list-overview',
  imports: [RouterLink, ResourceListSection, StatusCell, HealthCell],
  templateUrl: './domain-list-overview.html',
})
export class DomainListOverview {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly domainsService = inject(DomainsControllerService);

  /**
   * The first page alone: an overview shows a few rows and the full list is one link away. The
   * count beside the title is the whole list, which the page's own total reports.
   */
  protected readonly domains = pagedList(
    (page, pageSize) => this.domainsService.listDomains(page, pageSize),
    { pageSize: OVERVIEW_SIZE },
  );

  // Same noun and same feature as the domain list, so it reuses those keys.
  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().domains.listOverview;
    return this.domains.loading() || this.domains.error()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.domains.total());
  });
}
