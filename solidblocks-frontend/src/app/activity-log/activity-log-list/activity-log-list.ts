import { Component, computed, inject, signal } from '@angular/core';

import {
  ActivityLogControllerService,
  ActivityLogPageResponse,
  ActivityLogResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { load, LocalDateTimePipe, Paginator, ResourceListPage } from '../../shared';

const PAGE_SIZE = 50;

@Component({
  selector: 'blcks-activity-log-list',
  imports: [ResourceListPage, LocalDateTimePipe, Paginator],
  templateUrl: './activity-log-list.html',
})
export class ActivityLogList {
  private readonly activityLogService = inject(ActivityLogControllerService);
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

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
  protected readonly total = computed(() => this.pageData().total);

  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().activityLog.list;
    return this.loading() || this.loadError()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.total());
  });

  constructor() {
    this.fetch();
  }

  protected onPageChange(page: number): void {
    this.page.set(page);
    this.fetch();
  }

  private fetch(): void {
    load(this.activityLogService.listTenantActivityLog(this.page(), PAGE_SIZE), {
      loading: this.loading,
      error: this.loadError,
      value: this.pageData,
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
    return reference?.name ?? reference?.resourceId ?? '-';
  }
}
