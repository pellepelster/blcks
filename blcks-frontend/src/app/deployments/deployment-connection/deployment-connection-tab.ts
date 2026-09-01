import { Component, computed, inject, signal } from '@angular/core';

import { PostgresqlStandaloneControllerService, PostgresqlStandaloneResponse } from '../../api';
import { PostgresqlStandaloneConnection } from '../../postgresql-standalone/postgresql-standalone-connection/postgresql-standalone-connection';
import { loadOn } from '../../shared';
import { DeploymentStore } from '../deployment-store';

/**
 * The "Connection" tab of a deployment's view: what a client needs to reach this one rollout.
 *
 * The instance carries what is the same wherever it runs - the port, the superuser, its password -
 * and one host per environment it runs in, so the deployment's environment is what picks the host.
 * The reader chooses nothing: a deployment runs in exactly one environment and its page already
 * says which, the way its log and metrics tabs work.
 *
 * Which deployments carry this tab is stated once, in the registration; see deployment-tabs.ts.
 */
@Component({
  selector: 'blcks-deployment-connection-tab',
  imports: [PostgresqlStandaloneConnection],
  template: `<blcks-postgresql-standalone-connection
    [service]="service()"
    [loading]="loading()"
    [loadError]="loadError()"
    [environment]="environment()"
  />`,
})
export class DeploymentConnectionTab {
  private readonly store = inject(DeploymentStore);
  private readonly services = inject(PostgresqlStandaloneControllerService);

  protected readonly service = signal<PostgresqlStandaloneResponse | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);

  /** The one environment this rollout runs in; the tab shows that host and offers no choice. */
  protected readonly environment = computed(
    () => this.store.deployment.value()?.environment.id ?? null,
  );

  /**
   * The instance the rollout is of, named by the deployment the shell already read. Read here
   * rather than taken from a store: this tab is hosted by the deployment's view, which knows
   * nothing about the type beyond what the deployment says.
   */
  private readonly serviceId = computed(() => this.store.deployment.value()?.service.id ?? null);

  constructor() {
    loadOn(this.serviceId, (id) => this.services.getPostgresqlStandaloneService(id), {
      loading: this.loading,
      error: this.loadError,
      value: this.service,
    });
  }
}
