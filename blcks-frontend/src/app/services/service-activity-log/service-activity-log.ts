import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ActivityLog } from '../../activity-log/activity-log/activity-log';
import { DeploymentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { PickableEnvironment } from '../environment-picker/environment-picker';
import { ServiceEnvironment, serviceEnvironments } from '../service-environments';

/**
 * The "Activity log" tab a service type's view hosts: everything blcks recorded against the
 * service - its own changes and those of every rollout of it.
 *
 * Routed directly by each type's routes, the way {@link ServiceConnect} is: nothing here is
 * specific to a type, and the log of a service is the log of a service.
 *
 * The environment is a choice, as it is on the logs and the metrics tab: a service runs in
 * several at once and each is a rollout of its own, so "what happened to my service" is a
 * question about one of them. Narrowing leaves the service's own lines out - a create or an
 * update happened to the service and in no environment - which is why the whole log stays
 * reachable until an environment is picked, and why the environments are read before it.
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

  constructor() {
    // Only the choices: the log itself starts on the whole service, so it is readable before this
    // answers and does not have to be read again when it does.
    serviceEnvironments(this.deploymentsService, this.serviceId).subscribe({
      next: (environments) => this.environments.set(environments),
      error: () => this.environments.set([]),
    });
  }

  protected onEnvironmentChange(environmentId: string): void {
    this.selectedEnvironment.set(environmentId);
  }
}
