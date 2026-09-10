import { map } from 'rxjs';
import { Component, computed, inject, signal } from '@angular/core';

import { PostgresqlBackupsResponse, PostgresqlStandaloneControllerService } from '../../api';
import { ServiceStore } from '../../services/service-store';
import { WHOLE_LIST_PAGE_SIZE, loadOn } from '../../shared';
import { PostgresqlStandaloneBackups } from './postgresql-standalone-backups';

/**
 * The "Backups" tab of an instance's own view. The endpoint answers one entry per environment the
 * instance runs in - each is a server of its own with a repository of its own - and the reader
 * picks which of them to look at, the way the endpoints tab does.
 */
@Component({
  selector: 'blcks-postgresql-standalone-backups-tab',
  imports: [PostgresqlStandaloneBackups],
  template: `<blcks-postgresql-standalone-backups
    [backups]="selected()"
    [loading]="loading()"
    [loadError]="loadError()"
    [choices]="choices()"
    [selected]="selectedEnvironment()"
    (selectedChange)="picked.set($event)"
  />`,
})
export class PostgresqlStandaloneBackupsTab {
  private readonly store = inject(ServiceStore);
  private readonly services = inject(PostgresqlStandaloneControllerService);

  protected readonly backups = signal<PostgresqlBackupsResponse[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);

  private readonly serviceId = computed(() => this.store.service()?.id ?? null);

  /** The environments that answered, as the shared picker takes them. */
  protected readonly choices = computed(() =>
    this.backups().map((entry) => ({
      deploymentId: entry.deployment,
      environmentId: entry.environmentId,
      environmentName: entry.environmentName,
    })),
  );

  /** Null until a choice is made; the first environment is shown until then. */
  protected readonly picked = signal<string | null>(null);

  protected readonly selectedEnvironment = computed(
    () => this.picked() ?? this.choices()[0]?.environmentId ?? null,
  );

  protected readonly selected = computed(
    () =>
      this.backups().find((entry) => entry.environmentId === this.selectedEnvironment()) ?? null,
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
