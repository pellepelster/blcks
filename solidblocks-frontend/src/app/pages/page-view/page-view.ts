import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { ServicesControllerService, ServiceStatusResponse } from '../../api';
import { PageHeader } from '../../page-header/page-header';
import { HealthColorPipe, StatusColorPipe } from '../../shared';

/**
 * Read-only shell for services of type `pages`, AWS-console style: title with
 * the edit action, the summary card (name plus status/health as colored text
 * via the statusColor/healthColor pipes), then a secondary navigation whose
 * tabs are child routes — `configuration` hosts the generic {@link ServiceView},
 * `publish` the publishing add-ons (see pages.routes.ts).
 */
@Component({
  selector: 'app-page-view',
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    PageHeader,
    StatusColorPipe,
    HealthColorPipe,
  ],
  templateUrl: './page-view.html',
})
export class PageView {
  private readonly serviceService = inject(ServicesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly name = signal('');
  /** Latest status/health for the summary card; stays null when the status load fails. */
  protected readonly status = signal<ServiceStatusResponse | null>(null);

  constructor() {
    this.serviceService.get(this.id).subscribe({
      next: (service) => this.name.set(service.name),
      error: () => this.name.set(''),
    });
    this.serviceService.getServiceStatus(this.id).subscribe({
      next: (status) => this.status.set(status),
      error: () => this.status.set(null),
    });
  }
}
