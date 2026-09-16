import { Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { Auth } from './auth/auth';
import { HelpDrawer } from './help/help-drawer';
import { SideBar } from './side-bar/side-bar';

@Component({
  selector: 'blcks-root',
  imports: [RouterOutlet, SideBar, HelpDrawer],
  templateUrl: './blcks.html',
  styleUrl: './blcks.css',
})
export class App {
  protected readonly auth = inject(Auth);
}
