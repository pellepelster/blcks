import { Component, computed, inject, signal } from '@angular/core';

import { PostgresqlBackupsResponse, PostgresqlStandaloneControllerService } from '../../api';
import { loadOn } from '../../shared';
import { PostgresqlStandaloneStore } from '../postgresql-standalone-store';
import { PostgresqlStandaloneBackups } from './postgresql-standalone-backups';

/**
 * The "Backups" tab of an instance's own view. The endpoint answers one entry per environment the
 * instance runs in - each is a server of its own with a repository of its own - and the reader
 * picks which of them to look at, the way the connection tab does.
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
  private readonly store = inject(PostgresqlStandaloneStore);
  private readonly services = inject(PostgresqlStandaloneControllerService);

  protected readonly backups = signal<PostgresqlBackupsResponse[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);

  private readonly serviceId = computed(() => this.store.view.value().service?.id ?? null);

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
    loadOn(this.serviceId, (id) => this.services.listPostgresqlStandaloneBackups(id), {
      loading: this.loading,
      error: this.loadError,
      value: this.backups,
    });
  }
}
