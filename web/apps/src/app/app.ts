import { Component, inject } from '@angular/core';
import { Login } from './login/login';
import { Account } from './session/account';
import { Session } from './session/session';

import { Connect } from './connect/connect';

/** Where users connect the apps on their phone. */
@Component({
  selector: 'blcks-root',
  imports: [Connect, Login],
  templateUrl: './app.html',
  styleUrl: './app.css',
})
export class App {
  protected readonly session = inject(Session);
  protected readonly account = inject(Account);
}
