import { Component, inject } from '@angular/core';

import { ActivityLog } from '../activity-log/activity-log';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';

@Component({
  selector: 'blcks-activity-log-list',
  imports: [ActivityLog, PageHeader],
  templateUrl: './activity-log-list.html',
})
export class ActivityLogList {
  protected readonly t = inject(Translations).messages;
}
