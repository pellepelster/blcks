import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ActivityLog } from '../../activity-log/activity-log/activity-log';
import { Translations } from '../../i18n';

/**
 * The "Activity log" tab of a deployment's view: what blcks did to this one rollout - the steps
 * that put it there, and everything recorded against it since.
 *
 * All this adds to the shared {@link ActivityLog} is the route's deployment as the scope, which
 * is what narrows the log from the workspace to this rollout.
 */
@Component({
  selector: 'blcks-deployment-activity-log-tab',
  imports: [ActivityLog],
  template: `<div class="page page-full">
    <blcks-activity-log
      [entityId]="deploymentId"
      [subtitle]="t().activityLog.deployment.subtitle"
    />
  </div>`,
})
export class DeploymentActivityLogTab {
  protected readonly t = inject(Translations).messages;

  protected readonly deploymentId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;
}
