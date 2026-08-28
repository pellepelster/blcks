import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { PostgresqlStandaloneControllerService } from '../../api';
import { DeploymentLogs } from '../../deployments/deployment-logs/deployment-logs';
import { Translations } from '../../i18n';

/**
 * "Logs" tab of the postgresql-standalone view: what the instance itself writes, read from the
 * deployment it currently runs as. It is the same log the deployment's own page shows - a log
 * belongs to the rollout that wrote it - reached here because "what is my database saying" is a
 * question about the service, not about a rollout the reader never named.
 *
 * A service that was never deployed has no machine and therefore no log, which is a sentence
 * rather than an empty table.
 */
@Component({
  selector: 'blcks-postgresql-standalone-logs',
  imports: [DeploymentLogs],
  template: `
    @if (deployment(); as id) {
      <blcks-deployment-logs [deploymentId]="id" />
    } @else if (loaded()) {
      <div class="page">
        <p class="text-muted mb-0">{{ t().postgresql.logs.notDeployed }}</p>
      </div>
    }
  `,
})
export class PostgresqlStandaloneLogs {
  protected readonly t = inject(Translations).messages;

  private readonly postgresqlService = inject(PostgresqlStandaloneControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  /** The deployment whose log is shown; null until the service answers, and when it has none. */
  protected readonly deployment = signal<string | null>(null);
  /** Set once the service answered either way, so the empty state waits for it. */
  protected readonly loaded = signal(false);

  constructor() {
    this.postgresqlService.getPostgresqlStandaloneService(this.id).subscribe({
      next: (service) => {
        this.deployment.set(service.deployment ?? null);
        this.loaded.set(true);
      },
      error: () => this.loaded.set(true),
    });
  }
}
