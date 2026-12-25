import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { App } from './app';
import { appConfig } from './app.config';
import { ClusterModuleHealth, NetworkHealth, NodeHealth } from './health/network-health';
import { STORAGE_KEY } from './session/session';

function node(number: number, overrides: Partial<NodeHealth> = {}): NodeHealth {
  return {
    id: `node${number}`,
    address: `10.0.0.${number}:8080`,
    voter: true,
    reachability: 'direct',
    reachable_via: [],
    connections: [
      { direction: 'incoming', remote_address: `10.0.0.${number}:50000`, connected_seconds: 5 },
    ],
    round_trip_ms: 1.234,
    error: null,
    raft: {
      role: 'follower',
      term: 7,
      leader: 'node1',
      last_log_index: 42,
      last_applied: 42,
      connected_to: [],
    },
    entries_behind: 0,
    ...overrides,
  };
}

function health(overrides: Partial<NetworkHealth> = {}): NetworkHealth {
  return {
    status: 'healthy',
    node_id: 'node1',
    cluster_id: 'cluster-1',
    leader: 'node1',
    quorum: { voters: 2, reachable_voters: 2, available: true },
    nodes: [node(1, { reachability: 'self', round_trip_ms: null, connections: [] }), node(2)],
    ...overrides,
  };
}

function report(details: NetworkHealth): ClusterModuleHealth {
  return { name: 'cluster', status: details.status, details };
}

describe('App', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    sessionStorage.setItem(STORAGE_KEY, 'token');
    TestBed.configureTestingModule({
      providers: [...appConfig.providers, provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    sessionStorage.clear();
  });

  async function open() {
    const fixture = TestBed.createComponent(App);
    await TestBed.inject(Router).navigateByUrl('/');
    const settle = async () => {
      // The second round is for requests that start once the changes of the first one are rendered.
      // Fake timers without a delay take 1 ms if they are started by another timer.
      for (let round = 0; round < 2; round++) {
        await vi.advanceTimersByTimeAsync(1);
        fixture.detectChanges();
      }
    };
    const update = async (respond: () => void) => {
      respond();
      await settle();
    };
    await settle();
    const element = fixture.nativeElement as HTMLElement;
    const navigation = () => element.querySelector('.nav-item')!;
    const page = () => element.querySelector('blcks-status')!;
    const request = () => http.expectOne('/v1/health/cluster');
    const login = () => element.querySelector('blcks-login');
    const logIn = (token: string) =>
      update(() => {
        login()!.querySelector('input')!.value = token;
        login()!
          .querySelector('form')!
          .dispatchEvent(new Event('submit', { cancelable: true }));
      });
    return { element, login, logIn, navigation, page, request, update };
  }

  it('opens the status page, and shows the status in the navigation', async () => {
    const { navigation, page, request, update } = await open();
    expect(navigation().textContent).toContain('loading');
    await update(() => request().flush(report(health())));

    expect(navigation().getAttribute('href')).toBe('/status');
    expect(navigation().querySelector('.status-running')?.textContent).toBe('healthy');
    const rows = [...page().querySelectorAll('tbody tr')].map((row) => row.textContent);
    expect(rows).toHaveLength(2);
    expect(rows[0]).toContain('node1');
    expect(rows[0]).toContain('this node');
    expect(rows[1]).toContain('1.2 ms');
    expect(rows[1]).toContain('from 10.0.0.2:50000');
  });

  it('shows the details of an unavailable cluster, which come with an error response', async () => {
    const { navigation, page, request, update } = await open();
    const unavailable = health({
      status: 'unavailable',
      leader: null,
      quorum: { voters: 2, reachable_voters: 1, available: false },
      nodes: [
        node(1, { reachability: 'self' }),
        node(2, { reachability: 'unreachable', error: 'not connected', raft: null }),
      ],
    });
    await update(() =>
      request().flush(report(unavailable), { status: 503, statusText: 'Service Unavailable' }),
    );

    expect(navigation().querySelector('.status-failed')?.textContent).toBe('unavailable');
    expect(page().textContent).toContain('1 of 2');
    expect(page().querySelector('tbody .status-failed')?.getAttribute('title')).toBe(
      'not connected',
    );
    expect(page().querySelector('[role=alert]')).toBeNull();
  });

  it('refreshes, and keeps the last status while the node does not answer', async () => {
    const { navigation, page, request, update } = await open();
    await update(() => request().flush(report(health())));

    await vi.advanceTimersByTimeAsync(5000);
    await update(() => request().error(new ProgressEvent('error')));
    expect(navigation().textContent).toContain('offline');
    expect(page().querySelector('[role=alert]')?.textContent).toContain('does not answer');
    expect(page().querySelectorAll('tbody tr')).toHaveLength(2);

    await vi.advanceTimersByTimeAsync(5000);
    await update(() => request().flush(report(health({ status: 'degraded' }))));
    expect(navigation().querySelector('.status-degraded')?.textContent).toBe('degraded');
    expect(page().querySelector('[role=alert]')).toBeNull();
  });

  it('sends the token', async () => {
    const { request } = await open();
    expect(request().request.headers.get('Authorization')).toBe('Bearer token');
  });

  it('requires a valid token, and shows the opened page after the login', async () => {
    sessionStorage.clear();
    const { login, logIn, page, request, update } = await open();
    expect(page()).toBeNull();
    http.expectNone('/v1/health/cluster');

    await logIn('wrong');
    const rejected = http.expectOne('/v1/status');
    expect(rejected.request.headers.get('Authorization')).toBe('Bearer wrong');
    await update(() => rejected.flush('', { status: 401, statusText: 'Unauthorized' }));
    expect(login()!.querySelector('[role=alert]')?.textContent).toContain('not correct');

    await logIn('valid');
    await update(() => http.expectOne('/v1/status').error(new ProgressEvent('error')));
    expect(login()!.querySelector('[role=alert]')?.textContent).toContain('does not answer');
    expect(sessionStorage.getItem(STORAGE_KEY)).toBeNull();

    await logIn(' valid ');
    await update(() => http.expectOne('/v1/status').flush({}));
    expect(login()).toBeNull();
    expect(sessionStorage.getItem(STORAGE_KEY)).toBe('valid');
    const refresh = request();
    expect(refresh.request.headers.get('Authorization')).toBe('Bearer valid');
    await update(() => refresh.flush(report(health())));
    expect(page().querySelectorAll('tbody tr')).toHaveLength(2);
  });

  it('asks for the token again when it is not accepted anymore', async () => {
    const { login, request, update } = await open();
    await update(() => request().flush('', { status: 401, statusText: 'Unauthorized' }));

    expect(login()!.querySelector('[role=alert]')?.textContent).toContain('no longer accepted');
    expect(sessionStorage.getItem(STORAGE_KEY)).toBeNull();
    await vi.advanceTimersByTimeAsync(5000);
    http.expectNone('/v1/health/cluster');
  });

  it('forgets the token and the status on logout', async () => {
    const { element, login, logIn, navigation, request, update } = await open();
    await update(() => request().flush(report(health())));
    await update(() => element.querySelector<HTMLElement>('.log-out')!.click());

    expect(login()!.querySelector('[role=alert]')).toBeNull();
    expect(sessionStorage.getItem(STORAGE_KEY)).toBeNull();
    await vi.advanceTimersByTimeAsync(5000);
    http.expectNone('/v1/health/cluster');

    await logIn('valid');
    await update(() => http.expectOne('/v1/status').flush({}));
    expect(navigation().textContent).toContain('loading');
  });
});
