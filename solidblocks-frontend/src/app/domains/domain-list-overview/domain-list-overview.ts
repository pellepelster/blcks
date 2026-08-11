import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../../api';
import { countSubtitle, HealthColorPipe, load, StatusColorPipe } from '../../shared';

/**
 * Embeddable read-only domains overview: a labeled hairline rule with count and
 * the add action, then the card table. Router links are absolute, so any view
 * can host it; management lives in the domain view.
 */
@Component({
  selector: 'blcks-domain-list-overview',
  imports: [RouterLink, StatusColorPipe, HealthColorPipe],
  templateUrl: './domain-list-overview.html',
  styleUrl: './domain-list-overview.css',
})
export class DomainListOverview {
  private readonly domainsService = inject(DomainsControllerService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly domains = signal<DomainResponse[]>([]);

  protected readonly subtitle = computed(() =>
    this.loading() || this.loadError()
      ? 'domains'
      : countSubtitle(this.domains().length, 'domain', 'domains'),
  );

  constructor() {
    load(this.domainsService.listDomains(), {
      loading: this.loading,
      error: this.loadError,
      value: this.domains,
    });
  }
}
