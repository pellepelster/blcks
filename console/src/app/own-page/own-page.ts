import { Component, inject } from '@angular/core';

import { Account } from '../session/account';

/** All that users see who are no administrators (MODULE-9), and what is shown until the role is known. */
@Component({
  selector: 'blcks-own-page',
  template: `
    <main class="own-page">
      <div class="brand">solidblocks</div>
      @if (account.role()) {
        <p>
          You are logged in as <strong>{{ account.name() }}</strong
          >.
        </p>
        <p class="text-muted">There is nothing here for you yet.</p>
      } @else if (account.failed()) {
        <div class="alert alert-danger" role="alert">This node does not answer.</div>
        <button type="button" class="btn btn-primary" (click)="account.retry()">Try again</button>
      } @else {
        <p class="text-muted">Loading…</p>
      }
      <button type="button" class="btn btn-outline-secondary" (click)="account.logOut()">
        Log out
      </button>
    </main>
  `,
  styleUrl: './own-page.css',
})
export class OwnPage {
  protected readonly account = inject(Account);
}
