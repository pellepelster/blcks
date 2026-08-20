import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import {
  JavaSpringControllerService,
  JavaSpringResponse,
  ServicesControllerService,
  ServiceStatusResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel } from '../../shared';

/**
 * Read-only shell for services of type `java-spring`, like the pages view without the
 * edit action: such a service is its (immutable) name, so `configuration` is its only
 * tab and there is nothing to edit.
 */
@Component({
  selector: 'blcks-java-spring-view',
  imports: [RouterLink, RouterLinkActive, RouterOutlet, PageHeader, EntityOverviewPanel],
  templateUrl: './java-spring-view.html',
})
export class JavaSpringView {
  protected readonly t = inject(Translations).messages;

  private readonly javaSpringService = inject(JavaSpringControllerService);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  /** The service backing the summary card; stays null when the load fails. */
  protected readonly service = signal<JavaSpringResponse | null>(null);
  /** Latest status/health for the summary card; stays null when the status load fails. */
  protected readonly status = signal<ServiceStatusResponse | null>(null);

  constructor() {
    this.javaSpringService.getJavaSpringService(this.id).subscribe({
      next: (service) => this.service.set(service),
      error: () => this.service.set(null),
    });
    this.serviceService.getServiceStatus(this.id).subscribe({
      next: (status) => this.status.set(status),
      error: () => this.status.set(null),
    });
  }
}
