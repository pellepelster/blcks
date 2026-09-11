import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ActivityLog } from '../../activity-log/activity-log/activity-log';
import { DeploymentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { PickableEnvironment } from '../environment-picker/environment-picker';
import { ServiceEnvironment, serviceEnvironments } from '../service-environments';
import { load } from '../../shared';

/**
 * The "Activity log" tab a service type's view hosts: everything blcks recorded against the
 * service, its own changes and those of every deployment of it.
 *
 * Routed by each type's routes, like {@link ServiceConnect}, because nothing here is specific to a
 * type.
 *
 * The environment is a choice, as on the logs and metrics tabs, because a service runs in several
 * at once. Narrowing leaves the service's own lines out, which happened in no environment, so the
 * whole log stays reachable until an environment is picked.
 */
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

  /** The environments the service runs in; empty until they are read, and for one that runs nowhere. */
  private readonly environments = signal<ServiceEnvironment[]>([]);

  /**
   * "Every environment" first, then one entry per environment. The empty id is what narrows to
   * nothing, so that choice is the whole service's log - the lines of every environment plus the
   * service's own. A service deployed nowhere is offered nothing: one choice is not a choice.
   */
  protected readonly choices = computed<PickableEnvironment[]>(() => {
    const environments = this.environments();
    return environments.length === 0
      ? []
      : [
          { environmentId: '', environmentName: this.t().activityLog.service.allEnvironments },
          ...environments,
        ];
  });

  /** Empty is "every environment", which is where a reader starts. */
  protected readonly selectedEnvironment = signal<string>('');

  /**
   * The states of that read, which nothing renders: the log is the tab's subject and does not
   * depend on the environments, so a read that is on its way or failed only leaves the picker out.
   */
  private readonly loading = signal(true);
  private readonly failed = signal(false);

  constructor() {
    // Only the choices: the log itself starts on the whole service, so it is readable before this
    // answers and does not have to be read again when it does.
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
