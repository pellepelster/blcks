import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { computed, inject, Injectable } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { catchError, exhaustMap, map, Observable, of, scan, switchMap, timer } from 'rxjs';

import { Account } from '../session/account';
import { Session } from '../session/session';
import { HealthResponse, NetworkHealth, NodeStatus, Tone } from './network-health';
import { nodeViews } from './node-views';

const REFRESH_INTERVAL = 5000;

/** A module, which can be on several nodes. */
export interface NamedModule {
  /** The type, followed by a dot and the ID if that is not the default one. */
  key: string;
  name: string;
  /** Turned off, which is the same for all nodes (MODULE-8). */
  off: boolean;
}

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

/** Refreshes the health of the cluster for as long as an administrator is logged in (MODULE-9). */
@Injectable({ providedIn: 'root' })
export class Health {
  private readonly http = inject(HttpClient);

  private readonly session = inject(Session);
  private readonly account = inject(Account);
  private readonly token = computed(() =>
    this.account.role() === 'admin' ? this.session.token() : null,
  );

  private readonly state = toSignal(
    toObservable(this.token).pipe(switchMap((token) => (token ? this.refresh() : of(undefined)))),
  );

  readonly current = computed(() => this.state()?.health?.network ?? null);
  /** The health of each node with all its modules. */
  readonly nodes = computed(() => {
    const reports = this.state()?.health?.nodes ?? new Map<string, NodeStatus>();
    return nodeViews(this.current(), reports);
  });
  /** The modules of all nodes, each only once, by their names (MODULE-7). */
  readonly modules = computed<NamedModule[]>(() => {
    const modules = this.nodes().flatMap((node) => node.modules);
    const names = new Map(modules.map(({ id, name }) => [id, name]));
    const off = new Set(modules.filter((module) => module.off).map(({ id }) => id));
    return [...names]
      .map(([key, name]) => ({
        key,
        name: name.charAt(0).toUpperCase() + name.slice(1),
        off: off.has(key),
      }))
      .sort((a, b) => a.name.localeCompare(b.name) || a.key.localeCompare(b.key));
  });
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
    return this.http.get<HealthResponse>('/v1/admin/health').pipe(
      catchError((error: HttpErrorResponse) =>
        // An unavailable node is reported as 503, together with the details.
        of(error.status === 503 ? (error.error as HealthResponse | null) : null),
      ),
      map((health) => {
        const own = health?.nodes?.find((node) => node.self);
        const details = own?.modules['cluster']?.details;
        if (!health || !details || typeof details !== 'object') {
          return null;
        }
        const network = details as NetworkHealth;
        const nodes = new Map(health.nodes.map((node) => [node.id, node]));
        return { network, nodes };
      }),
    );
  }
}
