import { Routes } from '@angular/router';

import { ActivityLog } from './activity-log';
import { ActivityLogList } from './activity-log-list/activity-log-list';

export const activityLogRoutes: Routes = [
  {
    path: '',
    component: ActivityLog,
    children: [{ path: '', component: ActivityLogList }],
  },
];
