import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ActivityLog } from '../../activity-log/activity-log/activity-log';
import { Translations } from '../../i18n';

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
