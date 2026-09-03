import { Component, computed, inject, input, signal } from '@angular/core';
import { Subject } from 'rxjs';

import {
  ActivityLogControllerService,
  ActivityLogPageResponse,
  ActivityLogResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { LocalDateTimePipe, Paginator, ResourceListSection, poll } from '../../shared';

const PAGE_SIZE = 50;
const REFRESH_INTERVAL_MS = 10_000;

/**
 * The activity log of one scope, newest first: what blcks did, against which resource, and how
 * each step went. The same table wherever it is read - the workspace page, a service's tab, a
 * deployment's tab - because the entries are the same entries; only the scope differs.
 *
 * The scope is [entityId]: the log of that resource and of everything filed under it, which is
 * how the backend already stores a row - a deployment's line carries its service, so a service
 * reads its rollouts' lines as its own. Left out, the whole workspace is read.
 *
 * A page holds `PAGE_SIZE` root entries, each followed by its own sub-entries indented under it,
 * so a multi-step operation reads as one block instead of a run of unrelated lines.
 */
@Component({
  selector: 'blcks-activity-log',
  imports: [ResourceListSection, LocalDateTimePipe, Paginator],
  templateUrl: './activity-log.html',
})
export class ActivityLog {
  private readonly activityLogService = inject(ActivityLogControllerService);
  protected readonly t = inject(Translations).messages;

  /**
   * The resource whose log is read. Left out, the whole workspace is read, which is what the
   * workspace-wide page wants; a tab passes the service or the deployment it is the tab of.
   */
  readonly entityId = input<string>();
  /** The section head's label; empty leaves the head a rule carrying the refresh button. */
  readonly title = input('');
  readonly subtitle = input('');

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly page = signal(0);
  protected readonly pageData = signal<ActivityLogPageResponse>({
    entries: [],
    total: 0,
    page: 0,
    pageSize: PAGE_SIZE,
  });

  protected readonly entries = computed(() => this.pageData().entries);

  /**
   * A parent always precedes its sub-entries, so one pass over the page is enough. A root's
   * `parent` is serialized as null, not left out, so the test is loose on purpose.
   */
  protected readonly rows = computed(() => {
    const depths = new Map<string, number>();
    return this.entries().map((entry) => {
      const depth = entry.parent == null ? 0 : (depths.get(entry.parent) ?? 0) + 1;
      depths.set(entry.id, depth);
      return { entry, depth };
    });
  });
  protected readonly total = computed(() => this.pageData().total);

  /** A page change and the refresh button both ask for the next read now, not on the next tick. */
  private readonly reload = new Subject<void>();

  /**
   * The log grows on its own while the page is open, so it is polled rather than loaded. Started
   * here rather than in `ngOnInit`, which is no injection context: the first read is a timer
   * emission and lands after the change detection pass that binds [entityId], and each read takes
   * the input as it stands at that moment.
   */
  constructor() {
    poll(
      () => this.read(),
      REFRESH_INTERVAL_MS,
      { loading: this.loading, error: this.loadError, value: this.pageData },
      this.reload,
    );
  }

  /** The scoped endpoint when there is a scope, the workspace-wide one when there is not. */
  private read() {
    const entityId = this.entityId();
    return entityId === undefined
      ? this.activityLogService.listTenantActivityLog(this.page(), PAGE_SIZE)
      : this.activityLogService.listActivityLog(entityId, this.page(), PAGE_SIZE);
  }

  protected onPageChange(page: number): void {
    this.page.set(page);
    this.reload.next();
  }

  protected refresh(): void {
    this.reload.next();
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
