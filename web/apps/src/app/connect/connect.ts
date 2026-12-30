import { DOCUMENT } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, input, signal } from '@angular/core';
import { catchError, exhaustMap, map, merge, of, Subscription, timer } from 'rxjs';

import { Qr, qr } from './qr';

const POLL_MS = 2_000;

/** See `crates/http-api/src/endpoints/session/model.rs`. */
interface NewAppCode {
  code: string;
  expires_in_seconds: number;
}

type State =
  | { kind: 'start' | 'loading' | 'expired' | 'connected' }
  | { kind: 'shown'; qr: Qr; expiresAt: number }
  | { kind: 'failed'; message: string };

/**
 * Shows a QR code that an app logs in with once. Whoever scans it is logged in as the user, so it only
 * appears when it is asked for, and is never renewed by itself.
 */
@Component({
  selector: 'blcks-connect',
  templateUrl: './connect.html',
  styleUrl: './connect.css',
})
export class Connect {
  private readonly http = inject(HttpClient);
  private readonly location = inject(DOCUMENT).location;

  /** The email address of who is logged in. */
  readonly name = input.required<string>();

  protected readonly host = this.location.host;
  protected readonly state = signal<State>({ kind: 'start' });
  private readonly now = signal(Date.now());
  protected readonly remaining = computed(() => {
    const state = this.state();
    if (state.kind !== 'shown') {
      return '';
    }
    const seconds = Math.max(0, Math.ceil((state.expiresAt - this.now()) / 1000));
    return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
  });

  /** Requests a code, or waits until it is used. */
  private work?: Subscription;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.work?.unsubscribe());
  }

  protected request(): void {
    this.become({ kind: 'loading' });
    this.work = this.http.post<NewAppCode>('/v1/session/app/code', null).subscribe({
      next: (code) => this.show(code),
      error: (error: HttpErrorResponse) =>
        this.become({
          kind: 'failed',
          message:
            error.status === 403
              ? 'This login cannot connect an app.'
              : 'The code could not be created, try again.',
        }),
    });
  }

  private show({ code, expires_in_seconds }: NewAppCode): void {
    const now = Date.now();
    this.now.set(now);
    const expiresAt = now + expires_in_seconds * 1000;
    this.become({ kind: 'shown', qr: qr(this.link(code)), expiresAt });
    const status = this.http.get<{ used: boolean }>('/v1/session/app/code').pipe(
      map(({ used }) => used),
      // The next attempt can work, and the code expires in any case.
      catchError(() => of(false)),
    );
    this.work = merge(
      timer(1_000, 1_000).pipe(map(() => false)),
      timer(POLL_MS, POLL_MS).pipe(exhaustMap(() => status)),
    ).subscribe((used) => {
      this.now.set(Date.now());
      if (used) {
        this.become({ kind: 'connected' });
      } else if (this.now() >= expiresAt) {
        this.become({ kind: 'expired' });
      }
    });
  }

  /** Behind the `#`, so that no server gets it if somebody opens the link. The app reads it. */
  private link(code: string): string {
    const values = `token=${code}&user=${encodeURIComponent(this.name())}`;
    return `${this.location.origin}/apps/connect#${values}`;
  }

  private become(state: State): void {
    this.work?.unsubscribe();
    this.state.set(state);
  }
}
