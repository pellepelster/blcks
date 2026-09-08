import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ActivityLog } from '../../activity-log/activity-log/activity-log';
import { Translations } from '../../i18n';

/**
 * The "Activity log" tab of a server's view: what blcks did to this one machine - the steps that
 * provisioned it, and everything recorded against it since.
 *
 * All this adds to the shared {@link ActivityLog} is the route's server as the scope.
 */
@Component({
  selector: 'blcks-server-activity-log-tab',
  imports: [ActivityLog],
  template: `<div class="page page-full">
    <blcks-activity-log [entityId]="serverId" [subtitle]="t().activityLog.server.subtitle" />
  </div>`,
})
export class ServerActivityLogTab {
  protected readonly t = inject(Translations).messages;

  protected readonly serverId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;
}
