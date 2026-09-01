import { Component, computed, inject, signal } from '@angular/core';
import { Subject } from 'rxjs';

import {
  ActivityLogControllerService,
  ActivityLogPageResponse,
  ActivityLogResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { LocalDateTimePipe, Paginator, poll, ResourceListPage } from '../../shared';

const PAGE_SIZE = 50;
const REFRESH_INTERVAL_MS = 10_000;

@Component({
  selector: 'blcks-activity-log-list',
  imports: [ResourceListPage, LocalDateTimePipe, Paginator],
  templateUrl: './activity-log-list.html',
})
export class ActivityLogList {
  private readonly activityLogService = inject(ActivityLogControllerService);
  protected readonly t = inject(Translations).messages;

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

  /** The log grows on its own while the page is open, so it is polled rather than loaded. */
  constructor() {
    poll(
      () => this.activityLogService.listTenantActivityLog(this.page(), PAGE_SIZE),
      REFRESH_INTERVAL_MS,
      { loading: this.loading, error: this.loadError, value: this.pageData },
      this.reload,
    );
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
