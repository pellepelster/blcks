import { Component, inject } from '@angular/core';

import { ActivityLog } from '../activity-log/activity-log';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';

/**
 * The workspace-wide activity log page: every entry recorded against this workspace, whichever
 * resource it was recorded against. The table itself is {@link ActivityLog}, the same one a
 * service's and a deployment's tab render - this adds only the page's own header, and asks for
 * no scope, which is what reads the whole workspace.
 *
 * Spans the full width: the message column is free text, and a message that wraps is a message
 * read twice.
 */
@Component({
  selector: 'blcks-activity-log-list',
  imports: [ActivityLog, PageHeader],
  templateUrl: './activity-log-list.html',
})
export class ActivityLogList {
  protected readonly t = inject(Translations).messages;
}
