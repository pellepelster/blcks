import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../../api';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel } from '../../shared';

@Component({
  selector: 'app-domain-view',
  imports: [PageHeader, EntityOverviewPanel],
  templateUrl: './domain-view.html',
})
export class DomainView {
  private readonly domainsService = inject(DomainsControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly domain = signal<DomainResponse | null>(null);

  constructor() {
    this.domainsService.getDomain(this.id).subscribe({
      next: (domain) => {
        this.domain.set(domain);
        this.loading.set(false);
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }
}
