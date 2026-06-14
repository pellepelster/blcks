import { Routes } from '@angular/router';

import { Home } from './home/home';
import { Register } from './register/register';
import { InputStories } from './stories/input-stories';

export const routes: Routes = [
  { path: '', component: Home },
  { path: 'registration', component: Register },
  { path: 'stories/input', component: InputStories },
];
