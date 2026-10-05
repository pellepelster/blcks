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

const FIRST_RUN = Symbol('first run');

@Component({
  selector: 'blcks-activity-log',
  imports: [ResourceListBody, EnvironmentPicker, LocalDateTimePipe, Paginator],
  templateUrl: './activity-log.html',
})
export class ActivityLog {
  private readonly activityLogService = inject(ActivityLogControllerService);
  protected readonly t = inject(Translations).messages;

  readonly entityId = input<string>();

  readonly subtitle = input('');

  readonly environments = input<PickableEnvironment[]>([]);

  readonly selectedEnvironment = input<string | null>(null);

  readonly selectedEnvironmentChange = output<string>();

  protected readonly picksEnvironment = computed(() => this.environments().length > 0);

  private readonly environment = computed(() => this.selectedEnvironment() || undefined);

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
    { pageSize: PAGE_SIZE, pollMs: REFRESH_INTERVAL_MS, autoRead: false },
  );

  protected readonly rows = computed(() => {
    const depths = new Map<string, number>();
    return this.logs.items().map((entry) => {
      const depth = entry.parent == null ? 0 : (depths.get(entry.parent) ?? 0) + 1;
      depths.set(entry.id, depth);
      return { entry, depth };
    });
  });

  private lastEnvironment: string | undefined | typeof FIRST_RUN = FIRST_RUN;

  constructor() {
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
