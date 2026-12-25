import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { computed, inject, Injectable } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { catchError, exhaustMap, map, Observable, of, scan, switchMap, timer } from 'rxjs';

import { Session } from '../session/session';
import { HealthResponse, NetworkHealth, NodeStatus, Tone } from './network-health';

const REFRESH_INTERVAL = 5000;

interface Loaded {
  network: NetworkHealth;
  /** By the ID of the node. */
  nodes: Map<string, NodeStatus>;
}

interface State {
  /** The last known health, kept while the node does not answer. */
  health: Loaded | null;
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

  readonly current = computed(() => this.state()?.health?.network ?? null);
  /** The health of each node with all its modules, by the ID of the node. */
  readonly nodes = computed(() => this.state()?.health?.nodes ?? new Map<string, NodeStatus>());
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

  private load(): Observable<Loaded | null> {
    return this.http.get<HealthResponse>('/v1/health').pipe(
      catchError((error: HttpErrorResponse) =>
        // An unavailable node is reported as 503, together with the details.
        of(error.status === 503 ? (error.error as HealthResponse | null) : null),
      ),
      map((health) => {
        const details = health?.modules?.['cluster']?.details;
        if (!health || !details || typeof details !== 'object') {
          return null;
        }
        const network = details as NetworkHealth;
        const nodes = new Map(health.nodes.map((node) => [node.id, node]));
        // The node that answers has just checked itself.
        const report = { status: health.status, modules: health.modules };
        const own = { id: network.node_id, report, age_seconds: 0, via: null, error: null };
        nodes.set(network.node_id, own);
        return { network, nodes };
      }),
    );
  }
}
