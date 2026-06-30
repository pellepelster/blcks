import { Component, computed, inject, signal } from '@angular/core';

import { ActivityLogControllerService, ActivityLogResponse } from '../../api';
import { PageHeader } from '../../page-header/page-header';

@Component({
  selector: 'app-activity-log-list',
  imports: [PageHeader],
  templateUrl: './activity-log-list.html',
  styleUrl: './activity-log-list.css',
})
export class ActivityLogList {
  private readonly activityLogService = inject(ActivityLogControllerService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly entries = signal<ActivityLogResponse[]>([]);

  protected readonly subtitle = computed(() => {
    if (this.loading() || this.loadError()) {
      return 'activity for the current tenant';
    }
    const count = this.entries().length;
    return `${count} ${count === 1 ? 'entry' : 'entries'}`;
  });

  constructor() {
    this.activityLogService.listTenantActivityLog().subscribe({
      next: (page) => {
        this.entries.set(page.entries);
        this.loadError.set(false);
        this.loading.set(false);
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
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

  protected formatTimestamp(timestamp: string): string {
    const date = new Date(timestamp);
    return Number.isNaN(date.getTime()) ? timestamp : date.toLocaleString();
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
