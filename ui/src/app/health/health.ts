import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { computed, inject, Injectable } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { catchError, exhaustMap, map, Observable, of, scan, switchMap, timer } from 'rxjs';

import { Session } from '../session/session';
import { ClusterModuleHealth, NetworkHealth, Tone } from './network-health';

const REFRESH_INTERVAL = 5000;

interface State {
  /** The last known health, kept while the node does not answer. */
  health: NetworkHealth | null;
  /** False if the node did not answer the last request. */
  answered: boolean;
}

/** Refreshes the health of the cluster for as long as the user is logged in. */
@Injectable({ providedIn: 'root' })
export class Health {
  private readonly http = inject(HttpClient);

  private readonly state = toSignal(
    toObservable(inject(Session).token).pipe(
      switchMap((token) => (token ? this.refresh() : of(undefined))),
    ),
  );

  readonly current = computed(() => this.state()?.health ?? null);
  /** The node that serves this app does not answer, so everything shown is outdated. */
  readonly offline = computed(() => this.state()?.answered === false);

  readonly label = computed(() =>
    this.offline() ? 'offline' : (this.current()?.status ?? 'loading'),
  );
  readonly tone = computed<Tone>(() => {
    if (this.offline()) {
      return 'failed';
    }
    switch (this.current()?.status) {
      case 'healthy':
        return 'running';
      case 'degraded':
        return 'degraded';
      case 'unavailable':
        return 'failed';
      default:
        return 'stopped';
    }
  });

  private refresh(): Observable<State> {
    return timer(0, REFRESH_INTERVAL).pipe(
      exhaustMap(() => this.load()),
      scan(
        (previous: State, health) => ({
          health: health ?? previous.health,
          answered: health !== null,
        }),
        { health: null, answered: false },
      ),
    );
  }

  private load(): Observable<NetworkHealth | null> {
    return this.http.get<ClusterModuleHealth>('/v1/health/cluster').pipe(
      catchError((error: HttpErrorResponse) =>
        // An unavailable cluster is reported as 503, together with the details.
        of(error.status === 503 ? (error.error as ClusterModuleHealth | null) : null),
      ),
      map((health) => {
        const details = health?.details;
        return details && typeof details === 'object' ? details : null;
      }),
    );
  }
}
