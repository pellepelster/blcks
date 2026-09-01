import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import {
  PostgresqlStandaloneControllerService,
  PostgresqlStandaloneResponse,
  ServicesControllerService,
  ServiceStatusResponse,
  ServiceVersionResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { ServiceDeploy } from '../../services/service-deploy/service-deploy';
import { EntityOverviewPanel } from '../../shared';

/**
 * Shell for services of type `postgresql-standalone`: what the instance is, what a client needs
 * to reach it, what it says while it runs, and takeouts of what it holds. The databases and
 * users can be edited; the name and the PostgreSQL version are chosen on create and fixed
 * afterwards. There is no version history view.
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
  /** The stored configuration versions, oldest first; empty when the load fails. */
  private readonly versions = signal<ServiceVersionResponse[]>([]);

  /**
   * The newest stored configuration version, which is what deploying rolls out. Not the
   * response's `version` - that is the PostgreSQL major version the instance runs. Null until
   * the history is in - version 0 is a real version and a falsy number, so callers test
   * against null.
   */
  protected readonly currentVersion = computed(() => {
    const stored = this.versions();
    return stored.length > 0 ? stored[stored.length - 1].version : null;
  });

  constructor() {
    this.postgresqlService.getPostgresqlStandaloneService(this.id).subscribe({
      next: (service) => this.service.set(service),
      error: () => this.service.set(null),
    });
    this.serviceService.getServiceStatus(this.id).subscribe({
      next: (status) => this.status.set(status),
      error: () => this.status.set(null),
    });
    this.serviceService.getServiceVersions(this.id).subscribe({
      next: (versions) => this.versions.set([...versions].sort((a, b) => a.version - b.version)),
      error: () => this.versions.set([]),
    });
  }
}
