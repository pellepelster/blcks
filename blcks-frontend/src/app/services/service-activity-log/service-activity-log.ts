import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ActivityLog } from '../../activity-log/activity-log/activity-log';
import { Translations } from '../../i18n';

/**
 * The "Activity log" tab a service type's view hosts: everything blcks recorded against the
 * service - its own changes and those of every rollout of it, in every environment, because a
 * rollout's entry carries the service it is of.
 *
 * Routed directly by each type's routes, the way {@link ServiceConnect} is: nothing here is
 * specific to a type, and the log of a service is the log of a service.
 *
 * All this adds to the shared {@link ActivityLog} is the route's service as the scope. There is
 * no environment to pick, unlike the application log: an environment is a column of the table,
 * not a different log.
 */
@Component({
  selector: 'blcks-service-activity-log',
  imports: [ActivityLog],
  template: `<div class="page page-full">
    <blcks-activity-log [entityId]="serviceId" [subtitle]="t().activityLog.service.subtitle" />
  </div>`,
})
export class ServiceActivityLog {
  protected readonly t = inject(Translations).messages;

  protected readonly serviceId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;
}
