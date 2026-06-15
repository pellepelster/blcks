import { Routes } from '@angular/router';

import { authGuard } from './auth/auth-guard';
import { Home } from './home/home';
import { Register } from './register/register';
import { InputStories } from './stories/input-stories';

export const routes: Routes = [
  { path: '', component: Home },
  { path: 'registration', component: Register },
  {
    path: 'services',
    canActivate: [authGuard],
    loadChildren: () => import('./services/services.routes').then((m) => m.servicesRoutes),
  },
  { path: 'stories/input', component: InputStories },
];
