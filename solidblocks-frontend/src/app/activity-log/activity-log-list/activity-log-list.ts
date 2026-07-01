import { Component, computed, inject, signal } from '@angular/core';
import { map } from 'rxjs';

import { ActivityLogControllerService, ActivityLogResponse } from '../../api';
import { countSubtitle, load, LocalDateTimePipe, ResourceListPage } from '../../shared';

@Component({
  selector: 'app-activity-log-list',
  imports: [ResourceListPage, LocalDateTimePipe],
  templateUrl: './activity-log-list.html',
  styleUrl: './activity-log-list.css',
})
export class ActivityLogList {
  private readonly activityLogService = inject(ActivityLogControllerService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly entries = signal<ActivityLogResponse[]>([]);

  protected readonly subtitle = computed(() =>
    this.loading() || this.loadError()
      ? 'activity for the current tenant'
      : countSubtitle(this.entries().length, 'entry', 'entries'),
  );

  constructor() {
    load(this.activityLogService.listTenantActivityLog().pipe(map((page) => page.entries)), {
      loading: this.loading,
      error: this.loadError,
      value: this.entries,
    });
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
      entry.server ??
      entry.deployment ??
      entry.service ??
      entry.environment ??
      entry.resourceGroup ??
      entry.tenant;
    return reference?.name ?? reference?.resourceId ?? '—';
  }
}
