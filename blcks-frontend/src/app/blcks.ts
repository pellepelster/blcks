import { NgComponentOutlet } from '@angular/common';
import { afterNextRender, Component, effect, inject, signal, type Type } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { Auth } from './auth/auth';
import { ChatWidget } from './chat/chat-widget';
import { HelpDrawer } from './help/help-drawer';
import { SideBar } from './side-bar/side-bar';
import { isWelcomeClosedForLogin, isWelcomeDismissed } from './welcome/welcome-state';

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
    // after the first render, so the chat does not hold up the page; on every page, signed in or not
    const chat = inject(ChatWidget);
    afterNextRender(() => chat.load());

    effect(() => {
      if (
        this.auth.authenticated() &&
        !isWelcomeDismissed() &&
        !isWelcomeClosedForLogin(this.auth.authTime())
      ) {
        void import('./welcome/welcome-dialog').then(({ WelcomeDialog }) =>
          this.welcome.set(WelcomeDialog),
        );
      }
    });
  }
}
