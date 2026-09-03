import { Component, computed, inject, input, output } from '@angular/core';

import { PostgresqlBackupsResponse } from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentPicker } from '../../services/environment-picker/environment-picker';
import { ServiceEnvironment } from '../../services/service-environments';
import { LocalDateTimePipe, formatBytes } from '../../shared';

/** One backup as the table draws it: what pgbackrest said, in the words a reader uses. */
interface BackupRow {
  label: string;
  type: string;
  started: string;
  finished: string;
  databaseSize: string;
  repositorySize: string;
  error: boolean;
}

/**
 * "Backups" tab: what the instance has in its backup repository, as `pgbackrest info` reported it.
 *
 * The reading is the machine's, not the database's - the repository is written by the machine and
 * read back over an ssh session, which the backend caches for a minute. Nothing here starts or
 * restores a backup; this says what is there to restore from.
 *
 * The three states are the host's, like the connection tab beside it: a service view reads one
 * environment at a time and lets the reader pick, a deployment view names its own environment and
 * offers no choice.
 */
@Component({
  selector: 'blcks-postgresql-standalone-backups',
  imports: [EnvironmentPicker, LocalDateTimePipe],
  templateUrl: './postgresql-standalone-backups.html',
})
export class PostgresqlStandaloneBackups {
  protected readonly t = inject(Translations).messages;

  readonly backups = input.required<PostgresqlBackupsResponse | null>();
  readonly loading = input(false);
  readonly loadError = input(false);

  /** The environments the instance runs in; empty for a host that names its own. */
  readonly choices = input<ServiceEnvironment[]>([]);
  readonly selected = input<string | null>(null);

  /** The environment the reader picked; the host reads that one's repository. */
  readonly selectedChange = output<string>();

  /** A host that named the environment has nothing to pick between. */
  protected readonly picksEnvironment = computed(() => this.choices().length > 0);

  protected readonly rows = computed<BackupRow[]>(() =>
    (this.backups()?.backups ?? []).map((backup) => ({
      label: backup.label,
      type: this.typeLabel(backup.type),
      started: backup.started,
      // pgbackrest calls it the stop time; the reader is shown when the backup finished
      finished: backup.stopped,
      // what the cluster held, and what was written for it after compression
      databaseSize: formatBytes(backup.databaseSizeBytes),
      repositorySize:
        backup.repositorySizeBytes === null || backup.repositorySizeBytes === undefined
          ? '-'
          : formatBytes(backup.repositorySizeBytes),
      error: backup.error,
    })),
  );

  /**
   * The instance could not be asked at all - a machine that is down, an ssh session that failed.
   * The backend answers the entry with this flag rather than failing the whole request, and keeps
   * the reason in its own log: it is an ssh or pgbackrest fault that a reader cannot act on.
   */
  protected readonly unreachable = computed(() => this.backups()?.error === true);

  /**
   * The instance answered and pgbackrest cannot read the repository. A state of its own, because
   * the machine is fine and the backups are not: what to do about it differs. pgbackrest's own
   * wording stays in the controller log.
   */
  protected readonly repositoryProblem = computed(() => {
    const status = this.backups()?.status;
    return status !== undefined && status !== null && !repositoryOk(status.code);
  });

  protected readonly running = computed(() => this.backups()?.status?.backupRunning === true);

  /** `full`, `diff` and `incr` are pgbackrest's words; a reader gets the catalog's. */
  private typeLabel(type: string): string {
    const labels = this.t().postgresql.backups.type as Record<string, string | undefined>;
    return labels[type] ?? type;
  }
}

/**
 * Whether a repository status code is a fault. `0` is ok and `2` is "no valid backups" - a stanza
 * that was just created, which is a new instance rather than something wrong. pgbackrest's own
 * codes; see its documentation.
 */
function repositoryOk(code: number): boolean {
  return code === 0 || code === 2;
}
