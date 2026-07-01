import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { ActivityLogList } from './activity-log-list/activity-log-list';

export const activityLogRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [{ path: '', component: ActivityLogList }],
  },
];
