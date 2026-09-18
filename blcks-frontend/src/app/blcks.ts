import { NgComponentOutlet } from '@angular/common';
import { Component, effect, inject, signal, type Type } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { Auth } from './auth/auth';
import { HelpDrawer } from './help/help-drawer';
import { SideBar } from './side-bar/side-bar';
import { isWelcomeClosedThisSession, isWelcomeDismissed } from './welcome/welcome-state';

@Component({
  selector: 'blcks-root',
  imports: [RouterOutlet, SideBar, HelpDrawer, NgComponentOutlet],
  templateUrl: './blcks.html',
  styleUrl: './blcks.css',
})
export class App {
  protected readonly auth = inject(Auth);

  /**
   * The welcome dialog, imported only for a signed-in reader who will see it, so the dialog and
   * its markdown parser stay out of the initial bundle for everyone else.
   */
  protected readonly welcome = signal<Type<unknown> | undefined>(undefined);

  constructor() {
    effect(() => {
      if (this.auth.authenticated() && !isWelcomeDismissed() && !isWelcomeClosedThisSession()) {
        void import('./welcome/welcome-dialog').then(({ WelcomeDialog }) =>
          this.welcome.set(WelcomeDialog),
        );
      }
    });
  }
}
