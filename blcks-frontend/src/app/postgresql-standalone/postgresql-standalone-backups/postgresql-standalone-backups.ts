import { of } from 'rxjs';
import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';

import {
  PostgresqlBackupResponse,
  PostgresqlBackupsResponse,
  PostgresqlStandaloneControllerService,
} from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentScope } from '../../services/environment-picker/environment-scope';
import { ServiceEnvironmentChoice } from '../../services/service-environments';
import { LocalDateTimePipe, Paginator, RequestState, formatBytes, pagedList } from '../../shared';

interface BackupRow {
  label: string;
  type: string;
  started: string;
  finished: string;
  databaseSize: string;
  repositorySize: string;
  error: boolean;
}

@Component({
  selector: 'blcks-postgresql-standalone-backups',
  imports: [EnvironmentScope, LocalDateTimePipe, Paginator, RequestState],
  templateUrl: './postgresql-standalone-backups.html',
})
export class PostgresqlStandaloneBackups {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly backups = input.required<PostgresqlBackupsResponse | null>();
  readonly loading = input(false);
  readonly loadError = input(false);

  readonly serviceId = input.required<string | null>();

  private readonly services = inject(PostgresqlStandaloneControllerService);

  private readonly refreshed = signal<PostgresqlBackupsResponse | null>(null);

  protected readonly entry = computed(() => this.refreshed() ?? this.backups());

  protected readonly refreshing = signal(false);

  readonly choice = input.required<ServiceEnvironmentChoice>();

  protected readonly recoveryWindow = computed(() => {
    const backups = this.entry();
    if (!backups) return null;
    return this.translations.plural(
      this.t().postgresql.backups.recoveryWindow,
      backups.recoveryWindowDays,
    );
  });

  protected readonly list = pagedList<PostgresqlBackupResponse>(
    (page, pageSize) => {
      const service = this.serviceId();
      const environment = this.choice().selected();
      if (!service || !environment) {
        return of({ items: [], total: 0, page: 0, pageSize: pageSize ?? 0 });
      }
      return this.services.listPostgresqlStandaloneEnvironmentBackups(
        service,
        environment,
        page,
        pageSize,
      );
    },
    { autoRead: false },
  );

  constructor() {
    effect(() => {
      this.serviceId();
      this.choice().selected();
      untracked(() => {
        this.refreshed.set(null);
        this.list.reset();
      });
    });
  }

  protected refresh(): void {
    const service = this.serviceId();
    const environment = this.choice().selected();
    if (!service || !environment || this.refreshing()) {
      return;
    }

    this.refreshing.set(true);
    this.services.refreshPostgresqlStandaloneEnvironmentBackups(service, environment).subscribe({
      next: (entry) => {
        this.refreshed.set(entry);
        this.refreshing.set(false);
        this.list.reset();
      },
      error: () => this.refreshing.set(false),
    });
  }

  protected readonly rows = computed<BackupRow[]>(() =>
    this.list.items().map((backup) => ({
      label: backup.label,
      type: this.typeLabel(backup.type),
      started: backup.started,
      finished: backup.stopped,
      databaseSize: formatBytes(backup.databaseSizeBytes),
      repositorySize:
        backup.repositorySizeBytes === null || backup.repositorySizeBytes === undefined
          ? '-'
          : formatBytes(backup.repositorySizeBytes),
      error: backup.error,
    })),
  );

  protected readonly unreachable = computed(() => this.entry()?.error === true);

  protected readonly repositoryProblem = computed(() => {
    const status = this.entry()?.status;
    return status !== undefined && status !== null && !repositoryOk(status.code);
  });

  protected readonly running = computed(() => this.entry()?.status?.backupRunning === true);

  protected readonly deploying = computed(() => {
    const entry = this.entry();
    return entry !== null && !entry.error && !entry.status;
  });

  private typeLabel(type: string): string {
    const labels = this.t().postgresql.backups.type as Record<string, string | undefined>;
    return labels[type] ?? type;
  }
}

function repositoryOk(code: number): boolean {
  return code === 0 || code === 1 || code === 2;
}
