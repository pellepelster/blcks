import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../../api';

/**
 * "Configuration" tab of the domain view: the domain's settings. Domain names
 * are immutable and domains carry no further configuration yet, so this is a
 * read-only card.
 */
@Component({
  selector: 'app-domain-configuration',
  template: `
    <div class="page">
      @if (loadError()) {
        <div class="alert alert-danger" role="alert">Could not load the domain.</div>
      } @else if (domain(); as d) {
        <div class="card">
          <div class="card-body">
            <div class="label-mono">Name</div>
            <div class="font-mono fw-semibold">{{ d.name }}</div>
            <p class="text-muted small mb-0 mt-3">
              The domain name is immutable; there is no further configuration.
            </p>
          </div>
        </div>
      }
    </div>
  `,
})
export class DomainConfiguration {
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
