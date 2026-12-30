import { HttpClient } from '@angular/common/http';
import { computed, inject, Injectable, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { catchError, combineLatest, map, of, startWith, switchMap } from 'rxjs';

import { Session } from './session';

/** Who is logged in, see `crates/http-api/src/endpoints/session/model.rs`. */
interface SessionInfo {
  name: string;
  role: 'admin' | 'user';
  /** Several people can use the token, so it has no own settings. */
  shared: boolean;
}

interface State {
  info?: SessionInfo;
  failed?: boolean;
}

/** Knows who is logged in, and ends the session. */
@Injectable({ providedIn: 'root' })
export class Account {
  private readonly http = inject(HttpClient);
  private readonly session = inject(Session);
  private readonly attempt = signal(0);

  /** Undefined until it is known, also after another login. */
  private readonly state = toSignal(
    combineLatest([toObservable(this.session.token), toObservable(this.attempt)]).pipe(
      switchMap(([token]) => (token ? this.load() : of(undefined))),
    ),
  );

  readonly name = computed(() => this.state()?.info?.name);
  readonly role = computed(() => this.state()?.info?.role);
  readonly shared = computed(() => !!this.state()?.info?.shared);
  readonly failed = computed(() => !!this.state()?.failed);

  retry(): void {
    this.attempt.update((attempt) => attempt + 1);
  }

  /** Does not wait for the node, so that it also works if the node does not answer. */
  logOut(): void {
    const token = this.session.token();
    if (token) {
      // With its own header, because the session does not know the token anymore.
      const headers = { Authorization: `Bearer ${token}` };
      this.http.delete('/v1/session', { headers }).subscribe({ error: () => {} });
    }
    this.session.end();
  }

  private load() {
    return this.http.get<SessionInfo>('/v1/session').pipe(
      map((info): State => ({ info })),
      catchError(() => of<State>({ failed: true })),
      startWith<State>({}),
    );
  }
}
