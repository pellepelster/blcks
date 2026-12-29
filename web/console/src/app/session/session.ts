import { Injectable, signal } from '@angular/core';

export const STORAGE_KEY = 'blcks-token';

/** Keeps the token of the login until the tab is closed, or the node does not accept it anymore. */
@Injectable({ providedIn: 'root' })
export class Session {
  private readonly currentToken = signal(sessionStorage.getItem(STORAGE_KEY));
  private readonly wasRejected = signal(false);

  readonly token = this.currentToken.asReadonly();
  /** The last session ended because the node did not accept the token anymore. */
  readonly rejected = this.wasRejected.asReadonly();

  start(token: string): void {
    sessionStorage.setItem(STORAGE_KEY, token);
    this.wasRejected.set(false);
    this.currentToken.set(token);
  }

  end(rejected = false): void {
    sessionStorage.removeItem(STORAGE_KEY);
    this.wasRejected.set(rejected);
    this.currentToken.set(null);
  }
}
