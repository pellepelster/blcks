import { Routes } from '@angular/router';

import { ActivityLogList } from './activity-log-list/activity-log-list';

// The tenant activity log sits outside the SectionOutlet, whose container centres a page
// inside a fixed width: its message column is free text, which reads far better when the
// lines have the whole window and stop wrapping.
export const activityLogRoutes: Routes = [{ path: '', component: ActivityLogList }];
