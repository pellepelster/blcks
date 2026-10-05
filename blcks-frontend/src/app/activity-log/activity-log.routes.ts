import { Routes } from '@angular/router';

import { pageTitle } from '../shared';
import { ActivityLogList } from './activity-log-list/activity-log-list';

export const activityLogRoutes: Routes = [
  {
    path: '',
    component: ActivityLogList,
    data: pageTitle((t) => t.messages().activityLog.list.title),
  },
];
