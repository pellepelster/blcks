import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../../api';
import { Translations } from '../../i18n';

/**
 * "Configuration" tab of the domain view: the domain's settings. Domain names
 * are immutable and domains carry no further configuration yet, so this is a
 * read-only card.
 */
@Component({
  selector: 'blcks-domain-configuration',
  template: `
    <div class="page">
      @if (loadError()) {
        <div class="alert alert-danger" role="alert">
          {{ t().domains.configuration.errorText }}
        </div>
      } @else if (domain(); as d) {
        <div class="card">
          <div class="card-body">
            <div class="label-mono">{{ t().common.column.name }}</div>
            <div class="font-mono fw-semibold">{{ d.name }}</div>
            <p class="text-muted small mb-0 mt-3">{{ t().domains.configuration.immutable }}</p>
          </div>
        </div>
      }
    </div>
  `,
})
export class DomainConfiguration {
  protected readonly t = inject(Translations).messages;

  private readonly domainsService = inject(DomainsControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly domain = signal<DomainResponse | null>(null);
  protected readonly loadError = signal(false);

  constructor() {
    this.domainsService.getDomain(this.id).subscribe({
      next: (domain) => this.domain.set(domain),
      error: () => this.loadError.set(true),
    });
  }
}
