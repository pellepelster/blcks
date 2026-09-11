import { Component, computed, inject, input, output } from '@angular/core';

import { PostgresqlBackupsResponse } from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentPicker } from '../../services/environment-picker/environment-picker';
import { ServiceEnvironment } from '../../services/service-environments';
import { LocalDateTimePipe, RequestState, formatBytes } from '../../shared';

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
 * The "Backups" tab: what the instance has in its backup repository, as `pgbackrest info` reported
 * it.
 *
 * The reading is the server's, not the database's: the repository is written on the server and read
 * back over an ssh session, which the backend caches for a minute. Nothing here starts or restores
 * a backup.
 *
 * The three states are the host's, like the endpoints tab beside it: a service view reads one
 * environment at a time, a deployment view names its own.
 */
@Component({
  selector: 'blcks-postgresql-standalone-backups',
  imports: [EnvironmentPicker, LocalDateTimePipe, RequestState],
  templateUrl: './postgresql-standalone-backups.html',
})
export class PostgresqlStandaloneBackups {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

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

  /**
   * How long the instance is asked to keep its backups, in the reader's words.
   *
   * Stated whatever the repository says, because it is what the service is configured for and not
   * what the repository already holds. Null only while there is no answer at all to read it from.
   */
  protected readonly recoveryWindow = computed(() => {
    const backups = this.backups();
    if (!backups) return null;
    return this.translations.plural(
      this.t().postgresql.backups.recoveryWindow,
      backups.recoveryWindowDays,
    );
  });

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

  /**
   * The first rollout of this instance is not complete. The backend answers no status and no error
   * for it, because until the roles are applied there is nothing on the machine to ask and nothing
   * wrong either. The reader is told what to wait for rather than that the repository is empty.
   */
  protected readonly deploying = computed(() => {
    const entry = this.backups();
    return entry !== null && !entry.error && !entry.status;
  });

  /** `full`, `diff` and `incr` are pgbackrest's words; a reader gets the catalog's. */
  private typeLabel(type: string): string {
    const labels = this.t().postgresql.backups.type as Record<string, string | undefined>;
    return labels[type] ?? type;
  }
}

/**
 * Whether a repository status code is a fault. `0` is ok, `1` is a stanza not created yet and `2`
 * is one with no backup, all three of which are a repository that answered. pgbackrest's own
 * codes; see its documentation.
 *
 * The same three the controller keeps in `PgbackrestStatus.readable` and the `postgres_standalone`
 * role asserts on in `pgbackrest.yml`. A change here belongs in all three.
 */
function repositoryOk(code: number): boolean {
  return code === 0 || code === 1 || code === 2;
}
