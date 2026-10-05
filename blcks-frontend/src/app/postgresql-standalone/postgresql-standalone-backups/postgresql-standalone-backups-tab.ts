import { map } from 'rxjs';
import { Component, computed, effect, inject, signal } from '@angular/core';

import { PostgresqlBackupsResponse, PostgresqlStandaloneControllerService } from '../../api';
import { ServiceEnvironmentChoice } from '../../services/service-environments';
import { ServiceStore } from '../../services/service-store';
import { WHOLE_LIST_PAGE_SIZE, loadOn } from '../../shared';
import { PostgresqlStandaloneBackups } from './postgresql-standalone-backups';

@Component({
  selector: 'blcks-postgresql-standalone-backups-tab',
  imports: [PostgresqlStandaloneBackups],
  template: `<blcks-postgresql-standalone-backups
    [backups]="selected()"
    [loading]="loading()"
    [loadError]="loadError()"
    [choice]="choice"
    [serviceId]="serviceId()"
  />`,
})
export class PostgresqlStandaloneBackupsTab {
  private readonly store = inject(ServiceStore);
  private readonly services = inject(PostgresqlStandaloneControllerService);

  protected readonly backups = signal<PostgresqlBackupsResponse[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);

  protected readonly serviceId = computed(() => this.store.service()?.id ?? null);

  protected readonly choice = new ServiceEnvironmentChoice();

  protected readonly selected = computed(
    () => this.backups().find((entry) => entry.environmentId === this.choice.selected()) ?? null,
  );

  constructor() {
    effect(() =>
      this.choice.set(
        this.backups().map((entry) => ({
          deploymentId: entry.deployment,
          environmentId: entry.environmentId,
          environmentName: entry.environmentName,
          deployed: true,
        })),
      ),
    );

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
