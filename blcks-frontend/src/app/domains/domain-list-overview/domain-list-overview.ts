import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, loaded, ResourceListSection, StatusCell } from '../../shared';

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

  protected readonly domains = loaded<DomainResponse[]>(
    inject(DomainsControllerService).listDomains(),
    [],
  );

  // Same noun and same feature as the domain list, so it reuses those keys.
  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().domains.listOverview;
    return this.domains.loading() || this.domains.error()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.domains.value().length);
  });
}
