import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { HealthColorPipe, load, ResourceListPage, StatusColorPipe } from '../../shared';

@Component({
  selector: 'blcks-domain-list',
  imports: [RouterLink, ResourceListPage, StatusColorPipe, HealthColorPipe],
  templateUrl: './domain-list.html',
})
export class DomainList {
  private readonly domainsService = inject(DomainsControllerService);
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly domains = signal<DomainResponse[]>([]);

  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().domains.list;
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
