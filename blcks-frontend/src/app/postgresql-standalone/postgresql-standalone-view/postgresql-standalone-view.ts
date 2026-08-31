import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import {
  PostgresqlStandaloneControllerService,
  PostgresqlStandaloneResponse,
  ServicesControllerService,
  ServiceStatusResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { ServiceDeploy } from '../../services/service-deploy/service-deploy';
import { EntityOverviewPanel } from '../../shared';

/**
 * Read-only shell for services of type `postgresql-standalone`: what the instance is, what a
 * client needs to reach it, what it says while it runs, and takeouts of what it holds. There is
 * no edit action and no
 * version history - the name and the version are chosen on create and nothing about such a
 * service changes afterwards.
 *
 * Spans the full width, because it is routed outside the section's container: the log tab is a
 * table of lines, and a line that wraps is a line that is read twice. Each tab still caps its own
 * content where reading it wide would not help.
 */
@Component({
  selector: 'blcks-postgresql-standalone-view',
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
    ServiceDeploy,
  ],
  templateUrl: './postgresql-standalone-view.html',
})
export class PostgresqlStandaloneView {
  protected readonly t = inject(Translations).messages;

  private readonly postgresqlService = inject(PostgresqlStandaloneControllerService);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  /** The service backing the summary card; stays null when the load fails. */
  protected readonly service = signal<PostgresqlStandaloneResponse | null>(null);
  /** Latest status/health for the summary card; stays null when the status load fails. */
  protected readonly status = signal<ServiceStatusResponse | null>(null);

  constructor() {
    this.postgresqlService.getPostgresqlStandaloneService(this.id).subscribe({
      next: (service) => this.service.set(service),
      error: () => this.service.set(null),
    });
    this.serviceService.getServiceStatus(this.id).subscribe({
      next: (status) => this.status.set(status),
      error: () => this.status.set(null),
    });
  }
}
