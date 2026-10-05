import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ActivityLog } from '../../activity-log/activity-log/activity-log';
import { Translations } from '../../i18n';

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
