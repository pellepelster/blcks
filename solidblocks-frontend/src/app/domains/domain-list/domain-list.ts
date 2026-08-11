import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../../api';
import { Translations } from '../../i18n';
import {
  HealthColorPipe,
  HealthLabelPipe,
  load,
  ResourceListPage,
  StatusColorPipe,
  StatusLabelPipe,
} from '../../shared';

@Component({
  selector: 'blcks-domain-list',
  imports: [
    RouterLink,
    ResourceListPage,
    StatusColorPipe,
    HealthColorPipe,
    StatusLabelPipe,
    HealthLabelPipe,
  ],
  templateUrl: './domain-list.html',
})
export class DomainList {
  private readonly domainsService = inject(DomainsControllerService);
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly domains = signal<DomainResponse[]>([]);

  constructor() {
    load(this.domainsService.listDomains(), {
      loading: this.loading,
      error: this.loadError,
      value: this.domains,
    });
  }
}
