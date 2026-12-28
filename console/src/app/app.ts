import { Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { Login } from './login/login';
import { Session } from './session/session';
import { SideBar } from './side-bar/side-bar';

@Component({
  selector: 'blcks-root',
  imports: [Login, RouterOutlet, SideBar],
  template: `
    @if (session.token()) {
      <div class="blcks-shell">
        <blcks-side-bar />
        <main class="blcks-main"><router-outlet /></main>
      </div>
    } @else {
      <blcks-login />
    }
  `,
  styleUrl: './app.css',
})
export class App {
  protected readonly session = inject(Session);
}
