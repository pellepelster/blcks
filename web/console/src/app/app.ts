import { Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { Login } from './login/login';
import { OwnPage } from './own-page/own-page';
import { Account } from './session/account';
import { Session } from './session/session';
import { SideBar } from './side-bar/side-bar';

@Component({
  selector: 'blcks-root',
  imports: [Login, OwnPage, RouterOutlet, SideBar],
  template: `
    @if (!session.token()) {
      <blcks-login />
    } @else if (account.role() === 'admin') {
      <div class="blcks-shell">
        <blcks-side-bar />
        <main class="blcks-main"><router-outlet /></main>
      </div>
    } @else {
      <blcks-own-page />
    }
  `,
  styleUrl: './app.css',
})
export class App {
  protected readonly session = inject(Session);
  protected readonly account = inject(Account);
}
