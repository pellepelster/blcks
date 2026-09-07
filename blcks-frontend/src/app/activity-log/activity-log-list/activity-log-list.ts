import { Component, inject } from '@angular/core';

import { ActivityLog } from '../activity-log/activity-log';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';

/**
 * The workspace-wide activity log page: every entry recorded against this workspace, whichever
 * resource it names. The table is {@link ActivityLog}, the one a service's and a deployment's tab
 * render; this adds the page header and asks for no scope, which reads the whole workspace.
 *
 * Spans the full width, because the message column is free text and a wrapped message is read twice.
 */
@Component({
  selector: 'blcks-activity-log-list',
  imports: [ActivityLog, PageHeader],
  templateUrl: './activity-log-list.html',
})
export class ActivityLogList {
  protected readonly t = inject(Translations).messages;
}
