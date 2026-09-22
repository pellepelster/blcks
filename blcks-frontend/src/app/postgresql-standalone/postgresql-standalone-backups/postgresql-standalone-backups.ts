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
 * back over an ssh session, which the backend reads once and keeps for five minutes. Nothing here
 * starts or restores a backup.
 *
 * The backups are a page of their own, because a daily full backup with hourly incrementals leaves
 * one per hour of the recovery window. The whole repository is read on the backend and every page
 * is cut from that one reading, so turning a page costs no ssh session.
 *
 * [refresh] is what a reader who just took a backup needs: the entry the backend keeps outlives
 * the backup by up to its lifetime, and nothing else would hurry it.
 *
 * The three states are the host's, like the endpoints tab beside it: a service view reads one
 * environment at a time, a deployment view names its own.
 */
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

  /** The service whose repository is read; the page of backups is asked for per environment. */
  readonly serviceId = input.required<string | null>();

  private readonly services = inject(PostgresqlStandaloneControllerService);

  /**
   * What the refresh read back, which stands in for the entry the host holds.
   *
   * The host read its entry once and does not read it again, so without this the status and the
   * "a backup is running" line would still be the ones from before the refresh.
   */
  private readonly refreshed = signal<PostgresqlBackupsResponse | null>(null);

  /** The entry to read the state of this environment from: what the refresh said, else the host's. */
  protected readonly entry = computed(() => this.refreshed() ?? this.backups());

  protected readonly refreshing = signal(false);

  /**
   * Which environment's repository is read. The host fills it: a service view from the
   * environments that answered, a deployment view by naming its own.
   */
  readonly choice = input.required<ServiceEnvironmentChoice>();

  /**
   * How long the instance is asked to keep its backups, in the reader's words.
   *
   * Stated whatever the repository says, because it is what the service is configured for and not
   * what the repository already holds. Null only while there is no answer at all to read it from.
   */
  protected readonly recoveryWindow = computed(() => {
    const backups = this.entry();
    if (!backups) return null;
    return this.translations.plural(
      this.t().postgresql.backups.recoveryWindow,
      backups.recoveryWindowDays,
    );
  });

  /**
   * One page of the selected environment's backups.
   *
   * `autoRead` is off because the request reads inputs, which are bound after the constructor
   * runs; the effect below asks for the first page once they are in.
   */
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
    // A page of one environment says nothing about another, so a change of either goes back to
    // the first page - and what the refresh read belongs to the environment it was read for.
    effect(() => {
      this.serviceId();
      this.choice().selected();
      untracked(() => {
        this.refreshed.set(null);
        this.list.reset();
      });
    });
  }

  /**
   * Reads the repository again rather than answering from what the backend kept, and shows the
   * first page of what it says.
   */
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
      // The entry the host holds stays on screen: a refused refresh is not a repository that
      // cannot be read, and the reader can ask again.
      error: () => this.refreshing.set(false),
    });
  }

  protected readonly rows = computed<BackupRow[]>(() =>
    this.list.items().map((backup) => ({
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
  protected readonly unreachable = computed(() => this.entry()?.error === true);

  /**
   * The instance answered and pgbackrest cannot read the repository. A state of its own, because
   * the machine is fine and the backups are not: what to do about it differs. pgbackrest's own
   * wording stays in the controller log.
   */
  protected readonly repositoryProblem = computed(() => {
    const status = this.entry()?.status;
    return status !== undefined && status !== null && !repositoryOk(status.code);
  });

  protected readonly running = computed(() => this.entry()?.status?.backupRunning === true);

  /**
   * The first rollout of this instance is not complete. The backend answers no status and no error
   * for it, because until the roles are applied there is nothing on the machine to ask and nothing
   * wrong either. The reader is told what to wait for rather than that the repository is empty.
   */
  protected readonly deploying = computed(() => {
    const entry = this.entry();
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
