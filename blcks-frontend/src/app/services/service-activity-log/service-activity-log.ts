import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ActivityLog } from '../../activity-log/activity-log/activity-log';
import { DeploymentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { PickableEnvironment } from '../environment-picker/environment-picker';
import { ServiceEnvironment, serviceEnvironments } from '../service-environments';
import { load } from '../../shared';

@Component({
  selector: 'blcks-service-activity-log',
  imports: [ActivityLog],
  template: `<div class="page page-full">
    <blcks-activity-log
      [entityId]="serviceId"
      [subtitle]="t().activityLog.service.subtitle"
      [environments]="choices()"
      [selectedEnvironment]="selectedEnvironment()"
      (selectedEnvironmentChange)="onEnvironmentChange($event)"
    />
  </div>`,
})
export class ServiceActivityLog {
  private readonly deploymentsService = inject(DeploymentsControllerService);
  protected readonly t = inject(Translations).messages;

  protected readonly serviceId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  private readonly environments = signal<ServiceEnvironment[]>([]);

  protected readonly choices = computed<PickableEnvironment[]>(() => {
    const environments = this.environments();
    return environments.length === 0
      ? []
      : [
          { environmentId: '', environmentName: this.t().activityLog.service.allEnvironments },
          ...environments,
        ];
  });

  protected readonly selectedEnvironment = signal<string>('');

  private readonly loading = signal(true);
  private readonly failed = signal(false);

  constructor() {
    load(serviceEnvironments(this.deploymentsService, this.serviceId), {
      loading: this.loading,
      error: this.failed,
      value: this.environments,
    });
  }

  protected onEnvironmentChange(environmentId: string): void {
    this.selectedEnvironment.set(environmentId);
  }
}
