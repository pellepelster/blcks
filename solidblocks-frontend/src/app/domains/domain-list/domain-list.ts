import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../../api';
import {
  countSubtitle,
  HealthColorPipe,
  load,
  ResourceListPage,
  StatusColorPipe,
} from '../../shared';

@Component({
  selector: 'blcks-domain-list',
  imports: [RouterLink, ResourceListPage, StatusColorPipe, HealthColorPipe],
  templateUrl: './domain-list.html',
})
export class DomainList {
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
