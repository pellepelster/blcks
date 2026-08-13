import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../../api';
import { Translations } from '../../i18n';
import {
  HealthColorPipe,
  HealthLabelPipe,
  load,
  StatusColorPipe,
  StatusLabelPipe,
} from '../../shared';

/**
 * Embeddable read-only domains overview: a labeled hairline rule with count and
 * the add action, then the card table. Router links are absolute, so any view
 * can host it; management lives in the domain view.
 */
@Component({
  selector: 'blcks-domain-list-overview',
  imports: [RouterLink, StatusColorPipe, HealthColorPipe, StatusLabelPipe, HealthLabelPipe],
  templateUrl: './domain-list-overview.html',
  styleUrl: './domain-list-overview.css',
})
export class DomainListOverview {
  private readonly domainsService = inject(DomainsControllerService);
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly domains = signal<DomainResponse[]>([]);

  // Same noun and same feature as the domain list, so it reuses those keys.
  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().domains.listOverview;
    return this.loading() || this.loadError()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.domains().length);
  });

  constructor() {
    load(this.domainsService.listDomains(), {
      loading: this.loading,
      error: this.loadError,
      value: this.domains,
    });
  }
}
