import { Component, computed, effect, inject, input, output } from '@angular/core';

import { ActivityLogControllerService, ActivityLogResponse } from '../../api';
import { Translations } from '../../i18n';
import {
  EnvironmentPicker,
  PickableEnvironment,
} from '../../services/environment-picker/environment-picker';
import { LocalDateTimePipe, Paginator, pagedList } from '../../shared';
import { ResourceListBody } from '../../shared/resource-list/resource-list-body';

const PAGE_SIZE = 50;
const REFRESH_INTERVAL_MS = 10_000;

/** No environment has been seen yet, which no selection can be - undefined is "every environment". */
const FIRST_RUN = Symbol('first run');

/**
 * The activity log of one scope, newest first: what blcks did, against which resource, and how each
 * step went. The same table wherever it is read, because the entries are the same and only the
 * scope differs.
 *
 * The scope is [entityId]: that resource and everything filed under it, which is how the backend
 * stores a row - a deployment's line carries its service, so a service reads its deployments'
 * lines as its own. Left out, the whole tenant is read.
 *
 * A page holds `PAGE_SIZE` root entries, each followed by its sub-entries, so a multi-step
 * operation reads as one block.
 *
 * No section head: the toolbar carries the environment picker and the refresh button, where every
 * other tab puts them.
 */
@Component({
  selector: 'blcks-activity-log',
  imports: [ResourceListBody, EnvironmentPicker, LocalDateTimePipe, Paginator],
  templateUrl: './activity-log.html',
})
export class ActivityLog {
  private readonly activityLogService = inject(ActivityLogControllerService);
  protected readonly t = inject(Translations).messages;

  /**
   * The resource whose log is read. Left out, the whole tenant is read, which is what the
   * tenant-wide page wants; a tab passes the service or the deployment it is the tab of.
   */
  readonly entityId = input<string>();

  /** What the log is about, shown beside the toolbar; empty leaves the toolbar to itself. */
  readonly subtitle = input('');

  /**
   * The environments to pick between, empty for a host that reads one log. A service runs in
   * several and each has a log of its own - what its rollout did there, and what has happened to
   * it since - so a reader of one of them has to say which.
   */
  readonly environments = input<PickableEnvironment[]>([]);

  /**
   * The environment the log is narrowed to. Null or empty is the whole scope, which is what the
   * host's "every environment" choice selects - a service's own lines happened in no environment
   * and are only in that one.
   */
  readonly selectedEnvironment = input<string | null>(null);

  readonly selectedEnvironmentChange = output<string>();

  /** A host that offers no environments has nothing to pick between. */
  protected readonly picksEnvironment = computed(() => this.environments().length > 0);

  /**
   * The environment a read narrows to, undefined for the whole scope. Null and the empty id of
   * the "every environment" choice both mean the same thing, so they read as the same value and
   * moving between them is not a change.
   */
  private readonly environment = computed(() => this.selectedEnvironment() || undefined);

  /**
   * The entries of the page shown. Polled rather than loaded: the log grows while the page is
   * open. The scope and the chosen environment are read inside the request, so changing either is
   * a reset rather than a second wiring.
   */
  protected readonly logs = pagedList(
    (page, pageSize) => {
      const entityId = this.entityId();
      return entityId === undefined
        ? this.activityLogService.listTenantActivityLog(page, pageSize)
        : this.activityLogService.listActivityLog(
            entityId,
            page,
            pageSize,
            undefined,
            this.environment(),
          );
    },
    // the read names `entityId`, an input, thus the first one waits for the binding pass: with
    // a poll that wait is its own first tick
    { pageSize: PAGE_SIZE, pollMs: REFRESH_INTERVAL_MS, autoRead: false },
  );

  /**
   * A parent always precedes its sub-entries, so one pass over the page is enough. A root's
   * `parent` is serialized as null, not left out, so the test is loose on purpose.
   */
  protected readonly rows = computed(() => {
    const depths = new Map<string, number>();
    return this.logs.items().map((entry) => {
      const depth = entry.parent == null ? 0 : (depths.get(entry.parent) ?? 0) + 1;
      depths.set(entry.id, depth);
      return { entry, depth };
    });
  });

  /** What the picker stood at when it was last seen; [FIRST_RUN] until it has been. */
  private lastEnvironment: string | undefined | typeof FIRST_RUN = FIRST_RUN;

  constructor() {
    // A different environment is a different log, so it is read at once and from its first page
    // rather than from whichever page the previous one was on. Not on the first run: the poll's
    // own first tick reads that one, and a second read of it would only be a wasted request.
    effect(() => {
      const environment = this.environment();
      const changed = this.lastEnvironment !== FIRST_RUN && this.lastEnvironment !== environment;
      this.lastEnvironment = environment;

      if (changed) {
        this.logs.reset();
      }
    });
  }

  protected refresh(): void {
    this.logs.refresh();
  }

  /** The severity in the reader's language; one the catalog has not learned yet reads as it is. */
  protected severityLabel(severity: string): string {
    const labels: Record<string, string | undefined> = this.t().activityLog.severity;
    return labels[severity] ?? severity;
  }

  protected severityClass(severity: string): string {
    switch (severity) {
      case 'error':
        return 'text-bg-danger';
      case 'warning':
        return 'text-bg-warning';
      default:
        return 'text-bg-secondary';
    }
  }

  /** The most specific resource the entry is attached to, for the scope column. */
  protected scope(entry: ActivityLogResponse): string {
    const reference =
      entry.domain ??
      entry.server ??
      entry.deployment ??
      entry.service ??
      entry.environment ??
      entry.resourceGroup ??
      entry.tenant;
    return reference?.name ?? reference?.resourceId ?? '-';
  }
}
