import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { ServiceResponse, ServicesControllerService, ServiceStatusResponse } from '../../api';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel } from '../../shared';

/**
 * Read-only shell for services of type `pages`, AWS-console style: title with
 * the edit action, the shared {@link EntityOverviewPanel} summary card, then a
 * secondary navigation whose tabs are child routes — `configuration` hosts the
 * generic {@link ServiceView}, `publish` the publishing add-ons (see
 * pages.routes.ts).
 */
@Component({
  selector: 'app-page-view',
  imports: [RouterLink, RouterLinkActive, RouterOutlet, PageHeader, EntityOverviewPanel],
  templateUrl: './page-view.html',
})
export class PageView {
  private readonly serviceService = inject(ServicesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  /** The service backing the summary card; stays null when the load fails. */
  protected readonly service = signal<ServiceResponse | null>(null);
  /** Latest status/health for the summary card; stays null when the status load fails. */
  protected readonly status = signal<ServiceStatusResponse | null>(null);

  constructor() {
    this.serviceService.get(this.id).subscribe({
      next: (service) => this.service.set(service),
      error: () => this.service.set(null),
    });
    this.serviceService.getServiceStatus(this.id).subscribe({
      next: (status) => this.status.set(status),
      error: () => this.status.set(null),
    });
  }
}
