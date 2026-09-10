import { map } from 'rxjs';
import { Component, computed, inject, signal } from '@angular/core';

import { PostgresqlBackupsResponse, PostgresqlStandaloneControllerService } from '../../api';
import { PostgresqlStandaloneBackups } from '../../postgresql-standalone/postgresql-standalone-backups/postgresql-standalone-backups';
import { WHOLE_LIST_PAGE_SIZE, loadOn } from '../../shared';
import { DeploymentStore } from '../deployment-store';

/**
 * The "Backups" tab of a deployment's view: the repository of this one rollout's server.
 *
 * The endpoint answers every environment the instance runs in; this picks the one the deployment
 * is of and offers no choice, the way its log, metrics and endpoints tabs work. Which deployments
 * carry this tab is stated once, in the registration; see deployment-tabs.ts.
 */
@Component({
  selector: 'blcks-deployment-backups-tab',
  imports: [PostgresqlStandaloneBackups],
  template: `<blcks-postgresql-standalone-backups
    [backups]="selected()"
    [loading]="loading()"
    [loadError]="loadError()"
  />`,
})
export class DeploymentBackupsTab {
  private readonly store = inject(DeploymentStore);
  private readonly services = inject(PostgresqlStandaloneControllerService);

  protected readonly backups = signal<PostgresqlBackupsResponse[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);

  private readonly serviceId = computed(() => this.store.deployment.value()?.service.id ?? null);

  private readonly environmentId = computed(
    () => this.store.deployment.value()?.environment.id ?? null,
  );

  protected readonly selected = computed(
    () => this.backups().find((entry) => entry.environmentId === this.environmentId()) ?? null,
  );

  constructor() {
    // One row per environment the service runs in, which the picker enumerates, so the whole
    // list is read rather than a window of it; `solidblocks.limits` bounds how many there are.
    loadOn(
      this.serviceId,
      (id) =>
        this.services
          .listPostgresqlStandaloneBackups(id, 0, WHOLE_LIST_PAGE_SIZE)
          .pipe(map((page) => page.items)),
      {
        loading: this.loading,
        error: this.loadError,
        value: this.backups,
      },
    );
  }
}
