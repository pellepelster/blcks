import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { App } from './app';
import { appConfig } from './app.config';
import {
  HealthResponse,
  HealthStatus,
  NetworkHealth,
  NodeHealth,
  NodeStatus,
} from './health/network-health';
import { Session, STORAGE_KEY } from './session/session';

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

function status(
  id: string,
  health: HealthStatus,
  overrides: Partial<NodeStatus> = {},
  details: unknown = null,
): NodeStatus {
  return {
    id,
    self: false,
    status: health,
    modules: {
      'node-data': { name: 'Node data', status: 'healthy', details: { files: 1 } },
      cluster: { name: 'Cluster', status: health, details },
    },
    age_seconds: 4,
    via: null,
    error: null,
    ...overrides,
  };
}

function report(network: NetworkHealth, others: NodeStatus[] = []): HealthResponse {
  const own = status(network.node_id, network.status, { self: true, age_seconds: 0 }, network);
  return { status: network.status, nodes: [own, ...others] };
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

  async function open(role?: 'user' | 'unknown') {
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
    const request = () => http.expectOne('/v1/admin/health');
    const login = () => element.querySelector('blcks-login');
    const offerLogins = async (
      logins = [{ id: 'admin', path: 'login/admin', name: 'Admin token' }],
    ) => {
      await update(() => http.expectOne('/v1/logins').flush(logins));
      await offerForm(logins[0].id, [{ name: 'token', label: 'Admin token', secret: true }]);
    };
    const offerForm = (id: string, fields: object[]) =>
      update(() =>
        http
          .expectOne(`/v1/login/${id}/begin`)
          .flush({ type: 'form', message: null, fields, state: null }),
      );
    const logIn = (token: string) =>
      update(() => {
        login()!.querySelector('input')!.value = token;
        login()!
          .querySelector('form')!
          .dispatchEvent(new Event('submit', { cancelable: true }));
      });
    const identify = (role = 'admin', name = 'admin', shared = role === 'admin') =>
      update(() => http.expectOne('/v1/session').flush({ name, role, shared }));
    if (sessionStorage.getItem(STORAGE_KEY) && role !== 'unknown') {
      await identify(role);
    }
    return {
      element,
      identify,
      login,
      logIn,
      offerForm,
      offerLogins,
      navigation,
      page,
      request,
      update,
    };
  }

  it('opens the status page, and shows the status in the navigation', async () => {
    const { navigation, page, request, update } = await open();
    expect(navigation().textContent).toContain('loading');
    await update(() => request().flush(report(health())));

    expect(navigation().getAttribute('href')).toBe('/status');
    expect(navigation().querySelector('.status-running')?.textContent).toBe('healthy');
    const nodes = [...page().querySelectorAll('.node')].map((node) => node.textContent);
    expect(nodes).toHaveLength(2);
    expect(nodes[0]).toContain('node1');
    expect(nodes[0]).toContain('this node');
    expect(nodes[1]).toContain('10.0.0.2:8080');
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
    expect(page().querySelector('.facts .status-failed')?.getAttribute('title')).toBe(
      'not connected',
    );
    expect(page().querySelector('[role=alert]')).toBeNull();
  });

  it('shows the health of each module of each node', async () => {
    const { page, request, update } = await open();
    const others = [
      status('node2', 'degraded', { via: 'node3' }),
      status('node3', 'healthy', { error: 'not connected' }),
      status('node4', 'healthy', {
        status: null,
        modules: {},
        age_seconds: null,
        error: 'not connected',
      }),
    ];
    const network = health({
      nodes: [node(1, { reachability: 'self' }), node(2), node(3), node(4), node(5)],
    });
    await update(() => request().flush(report(network, others)));

    const text = (element: Element, selector: string) =>
      [...element.querySelectorAll(selector)].map((found) => found.textContent.trim());
    const cards = [...page().querySelectorAll('.node')];
    const first = (selector: string) => cards.map((card) => text(card, selector)[0]);
    expect(first('.node-id')).toEqual(['node1', 'node2', 'node3', 'node4', 'node5']);
    expect(first('summary .dot')).toEqual(['healthy', 'degraded', 'unknown', 'unknown', 'unknown']);
    expect(first('.note')).toEqual([
      '0 s ago',
      '4 s ago, through node3',
      'not connected, last known: healthy, 4 s ago',
      'not connected',
      'not checked yet',
    ]);

    // Only problems have a label.
    expect(first('summary .status')).toEqual([
      undefined,
      'degraded',
      'unknown',
      'unknown',
      'unknown',
    ]);

    const modules = [...cards[1].querySelectorAll('.module')];
    expect(modules.map((module) => text(module, '.dot')[0])).toEqual(['healthy', 'degraded']);
    expect(modules.map((module) => text(module, '.status'))).toEqual([[], ['degraded']]);
    expect(text(modules[0], 'dt')).toEqual(['files']);
    expect(text(modules[0], 'dd')).toEqual(['1']);
    expect(text(modules[1], 'dt')).toEqual([
      'Reachability',
      'Address',
      'Role',
      'Term',
      'Applied',
      'Behind',
      'Round trip',
      'Connections',
    ]);
    expect(text(modules[1], 'dd')).toContain('from 10.0.0.2:50000');
    expect(text(modules[1], 'dd')).toContain('1.2 ms');
    // Old statuses do not look like current ones.
    expect(text(cards[2], '.module .dot.status-text-stopped')).toEqual([
      'last known: healthy',
      'last known: healthy',
    ]);
    expect(text(cards[2], '.module .status')).toEqual([]);
    // Its reachability is current, and also known without a report.
    expect(text(cards[2], '.module dd')).toContain('direct');
    expect(text(cards[3], '.module .dot')).toEqual(['unknown']);
    expect(text(cards[3], '.module dd')).toContain('10.0.0.4:8080');
    expect(cards.map((card) => text(card, '.this-node').length)).toEqual([1, 0, 0, 0, 0]);
  });

  it('shows the details of modules with their units', async () => {
    const { page, request, update } = await open();
    const other = status('node2', 'healthy');
    const details = {
      files: 12,
      free_bytes: 5 * 1024 ** 4,
      small_bytes: 1023,
      error: null,
    };
    other.modules = { 'node-data': { name: 'Node data', status: 'healthy', details } };
    await update(() => request().flush(report(health(), [other])));

    const facts = page().querySelectorAll('.node')[1].querySelectorAll('.module .facts');
    const text = [...facts[0].children].map((fact) =>
      [...fact.children].map((part) => part.textContent.trim()).join(': '),
    );
    expect(text).toEqual(['files: 12', 'free: 5.0 TiB', 'small: 1023 B']);
  });

  it('refreshes, and keeps the last status while the node does not answer', async () => {
    const { navigation, page, request, update } = await open();
    await update(() => request().flush(report(health())));

    await vi.advanceTimersByTimeAsync(5000);
    await update(() => request().error(new ProgressEvent('error')));
    expect(navigation().textContent).toContain('offline');
    expect(page().querySelector('[role=alert]')?.textContent).toContain('does not answer');
    expect(page().querySelectorAll('.node')).toHaveLength(2);

    await vi.advanceTimersByTimeAsync(5000);
    await update(() => request().flush(report(health({ status: 'degraded' }))));
    expect(navigation().querySelector('.status-degraded')?.textContent).toBe('degraded');
    expect(page().querySelector('[role=alert]')).toBeNull();
  });

  it('links to the description of the API', async () => {
    const { element } = await open();
    const links = [...element.querySelectorAll('.nav-item')];
    const link = links.find((link) => link.textContent.trim() === 'API');
    expect(link?.getAttribute('href')).toBe('swagger/index.html');
  });

  it('sends the token', async () => {
    const { request } = await open();
    expect(request().request.headers.get('Authorization')).toBe('Bearer token');
  });

  it('requires a login, and shows the opened page after it', async () => {
    sessionStorage.clear();
    const { identify, login, logIn, offerLogins, page, request, update } = await open();
    expect(page()).toBeNull();
    http.expectNone('/v1/admin/health');
    await offerLogins();
    expect(login()!.querySelector('label')?.textContent).toBe('Admin token');
    expect(login()!.querySelector('input')?.type).toBe('password');
    const complete = () => http.expectOne('/v1/login/admin/complete');
    const alert = () => login()!.querySelector('[role=alert]')?.textContent;

    await logIn('wrong');
    const rejected = complete();
    expect(rejected.request.body).toEqual({ token: 'wrong' });
    expect(rejected.request.headers.has('Authorization')).toBe(false);
    await update(() => rejected.flush('', { status: 401, statusText: 'Unauthorized' }));
    expect(alert()).toContain('not correct');

    await logIn('wrong');
    await update(() => complete().flush('', { status: 429, statusText: 'Too Many Requests' }));
    expect(alert()).toContain('Too many');

    await logIn('valid');
    await update(() => complete().error(new ProgressEvent('error')));
    expect(alert()).toContain('does not answer');
    expect(sessionStorage.getItem(STORAGE_KEY)).toBeNull();

    await logIn('valid');
    await update(() => complete().flush({ token: 'session' }));
    expect(login()).toBeNull();
    expect(sessionStorage.getItem(STORAGE_KEY)).toBe('session');
    await identify();
    const refresh = request();
    expect(refresh.request.headers.get('Authorization')).toBe('Bearer session');
    await update(() => refresh.flush(report(health())));
    expect(page().querySelectorAll('.node')).toHaveLength(2);
  });

  it('offers all ways to log in', async () => {
    sessionStorage.clear();
    const { login, offerForm, offerLogins, update } = await open();
    await offerLogins([
      { id: 'admin', path: 'login/admin', name: 'Admin token' },
      { id: 'password', path: 'login/password', name: 'password' },
    ]);
    const buttons = () => [...login()!.querySelectorAll<HTMLElement>('.btn-group button')];
    expect(buttons().map((button) => button.getAttribute('aria-pressed'))).toEqual([
      'true',
      'false',
    ]);
    await update(() => buttons()[1].click());
    await offerForm('password', [
      { name: 'user', label: 'User', secret: false },
      { name: 'password', label: 'Password', secret: true },
    ]);
    expect([...login()!.querySelectorAll('input')].map((input) => input.type)).toEqual([
      'text',
      'password',
    ]);
  });

  it('can need several steps to log in', async () => {
    sessionStorage.clear();
    const { identify, login, logIn, offerForm, offerLogins, request, update } = await open();
    await offerLogins();
    const complete = () => http.expectOne('/v1/login/admin/complete');
    const label = () => login()!.querySelector('label')?.textContent;
    const next = {
      type: 'form',
      message: 'A code was sent.',
      fields: [{ name: 'code', label: 'Code', secret: false }],
      state: 'a1',
    };
    await logIn('valid');
    await update(() => complete().flush(next));
    expect(login()!.textContent).toContain('A code was sent.');
    expect(label()).toBe('Code');

    const startAgain = [...login()!.querySelectorAll('button')].find((button) =>
      button.textContent.includes('Start again'),
    );
    await update(() => startAgain!.click());
    await offerForm('admin', [{ name: 'token', label: 'Admin token', secret: true }]);
    expect(label()).toBe('Admin token');

    await logIn('valid');
    await update(() => complete().flush(next));
    await logIn('1234');
    const last = complete();
    expect(last.request.body).toEqual({ code: '1234', state: 'a1' });
    await update(() => last.flush({ token: 'session', expires_in_seconds: 60 }));
    expect(login()).toBeNull();
    await identify();
    expect(request().request.headers.get('Authorization')).toBe('Bearer session');
  });

  it('can try again if the node does not answer before the login', async () => {
    sessionStorage.clear();
    const { login, offerLogins, update } = await open();
    await update(() => http.expectOne('/v1/logins').error(new ProgressEvent('error')));
    expect(login()!.querySelector('[role=alert]')?.textContent).toContain('does not answer');
    await update(() => login()!.querySelector('button')!.click());
    await offerLogins();
    expect(login()!.querySelector('input')).not.toBeNull();
    expect(login()!.querySelector('[role=alert]')).toBeNull();
  });

  it('asks for a login again when the session is not accepted anymore', async () => {
    const { login, request, update } = await open();
    await update(() => request().flush('', { status: 401, statusText: 'Unauthorized' }));

    expect(login()!.querySelector('[role=alert]')?.textContent).toContain('has ended');
    expect(sessionStorage.getItem(STORAGE_KEY)).toBeNull();
    await vi.advanceTimersByTimeAsync(5000);
    http.expectNone('/v1/admin/health');
  });

  it('ends the session and forgets the status on logout', async () => {
    const { element, identify, login, logIn, offerLogins, navigation, request, update } =
      await open();
    await update(() => request().flush(report(health())));
    await update(() => element.querySelector<HTMLElement>('.log-out')!.click());
    // Does not wait for it, and its failure does not matter.
    const end = http.expectOne({ method: 'DELETE', url: '/v1/session' });
    expect(end.request.headers.get('Authorization')).toBe('Bearer token');
    await update(() => end.flush('', { status: 401, statusText: 'Unauthorized' }));

    expect(login()!.querySelector('[role=alert]')).toBeNull();
    expect(sessionStorage.getItem(STORAGE_KEY)).toBeNull();
    await vi.advanceTimersByTimeAsync(5000);
    http.expectNone('/v1/admin/health');

    await offerLogins();
    await logIn('valid');
    await update(() => http.expectOne('/v1/login/admin/complete').flush({ token: 'session' }));
    await identify();
    expect(navigation().textContent).toContain('loading');
  });

  it('module_9: does not ask for the health if a user logs in after an administrator', async () => {
    const { element, identify, logIn, offerLogins, request, update } = await open();
    await update(() => request().flush(report(health())));
    await update(() => element.querySelector<HTMLElement>('.log-out')!.click());
    http.expectOne({ method: 'DELETE', url: '/v1/session' }).flush(null);
    await offerLogins();
    await logIn('valid');
    await update(() => http.expectOne('/v1/login/admin/complete').flush({ token: 'session' }));
    await identify('user');
    await vi.advanceTimersByTimeAsync(5000);
    http.expectNone('/v1/admin/health');
    expect(element.textContent).toContain('You are logged in as admin.');
  });

  it('module_9: shows nothing about the cluster to a user', async () => {
    const { element, identify, logIn, login, offerLogins, update } = await open('unknown');
    expect(element.textContent).toContain('Loading…');
    http.expectNone('/v1/admin/health');
    await identify('user', 'ada@example.org');
    expect(element.textContent).toContain('You are logged in as ada@example.org.');
    await update(() => http.expectOne('/v1/settings').flush([]));
    expect(element.textContent).toContain('There is nothing to set yet.');
    for (const hidden of ['blcks-side-bar', 'router-outlet', 'blcks-status']) {
      expect(element.querySelector(hidden)).toBeNull();
    }
    await vi.advanceTimersByTimeAsync(5000);
    http.verify();

    const logOut = [...element.querySelectorAll('button')].find((button) =>
      button.textContent.includes('Log out'),
    )!;
    await update(() => logOut.click());
    http.expectOne({ method: 'DELETE', url: '/v1/session' }).flush(null);
    expect(login()).not.toBeNull();
    // The next one can have another role, so the last one is not shown until then.
    await offerLogins();
    await logIn('valid');
    await update(() => http.expectOne('/v1/login/admin/complete').flush({ token: 'session' }));
    expect(element.textContent).not.toContain('ada@example.org');
    await identify();
    expect(element.querySelector('blcks-side-bar')).not.toBeNull();
    http.expectOne('/v1/admin/health');
  });

  it('shows the own settings to an administrator, but not with the admin token', async () => {
    const { element, identify, update } = await open('unknown');
    await identify('admin', 'ada@example.org', false);
    const link = () => element.querySelector<HTMLElement>('[href="/my-settings"]');
    await update(() => link()!.click());
    await update(() => http.expectOne('/v1/settings').flush([]));
    expect(element.querySelector('h1')!.textContent).toBe('My settings');

    await update(() => TestBed.inject(Session).start('other'));
    await identify();
    expect(link()).toBeNull();
  });

  it('can try again if it is not known who is logged in', async () => {
    const { element, identify, update } = await open('unknown');
    await update(() => http.expectOne('/v1/session').error(new ProgressEvent('error')));
    expect(element.querySelector('[role=alert]')?.textContent).toContain('does not answer');
    expect(sessionStorage.getItem(STORAGE_KEY)).toBe('token');
    await update(() => element.querySelector<HTMLElement>('.btn-primary')!.click());
    await identify();
    expect(element.querySelector('blcks-side-bar')).not.toBeNull();
  });

  it('module_7: has an entry and a page for each module', async () => {
    const { element, request, update } = await open();
    const entries = () => [
      ...element.querySelectorAll<HTMLAnchorElement>('[aria-label=Modules] .nav-item'),
    ];
    expect(entries()).toEqual([]);
    const second = { name: 'other', status: 'degraded' as const, details: { files: 7 } };
    const other = status('node2', 'degraded');
    other.modules['test.second'] = second;
    await update(() => request().flush(report(health(), [other])));
    const texts = entries().map((entry) => entry.textContent.trim());
    expect(texts).toEqual(['Cluster', 'Node data', 'Other']);
    const paths = entries().map((entry) => entry.getAttribute('href'));
    // Without a dot, because the server takes such a path for a file.
    expect(paths).toEqual(['/modules/cluster', '/modules/node-data', '/modules/test/second']);

    const page = () => element.querySelector('blcks-module')!;
    const nodes = () =>
      [...page().querySelectorAll('.module-name')].map((name) => name.textContent.trim());
    await update(() => entries()[1].click());
    await update(() => http.expectOne('/v1/admin/configuration').flush([]));
    expect(page().querySelector('h1')?.textContent).toBe('Node data');
    expect(nodes()).toEqual(['node1', 'node2']);
    expect(page().querySelector('form')).toBeNull();
    // There is nothing else to show for a module without settings.
    const tabs = () => [...page().querySelectorAll<HTMLAnchorElement>('.nav-link')];
    const shownTabs = () =>
      tabs().map((tab) => [tab.textContent.trim(), tab.getAttribute('aria-current')]);
    expect(shownTabs()).toEqual([['Status', 'page']]);
    expect(entries().map((entry) => entry.classList.contains('active'))).toEqual([
      false,
      true,
      false,
    ]);

    await update(() => entries()[2].click());
    const settings = {
      id: 'test.second',
      path: 'test/second',
      name: 'other',
      description: 'A test.',
      enabled: null,
      settings: [
        { name: 'size', label: 'Size', description: '', type: 'text', default: '', max_length: 9 },
      ],
    };
    expect(tabs()).toEqual([]);
    await update(() => http.expectOne('/v1/admin/configuration').flush([settings]));
    await update(() =>
      http
        .expectOne('/v1/test/second/admin/configuration')
        .flush({ values: { size: 'a' }, secrets: {} }),
    );
    expect(page().querySelector('h1')?.textContent).toBe('Other');
    expect(shownTabs()).toEqual([
      ['Configuration', 'page'],
      ['Status', null],
    ]);
    const panel = () => page().querySelector<HTMLElement>('blcks-settings-panel')!;
    expect(panel().hidden).toBe(false);
    expect(panel().textContent).toContain('A test.');
    expect(nodes()).toEqual([]);
    const field = () => panel().querySelector('input')!;
    await update(() => {
      field().value = 'b';
      field().dispatchEvent(new Event('input'));
    });

    await update(() => tabs()[1].click());
    expect(TestBed.inject(Router).url).toBe('/modules/test/second?tab=status');
    expect(entries()[2].classList.contains('active')).toBe(true);
    expect(panel().hidden).toBe(true);
    expect(nodes()).toEqual(['node2']);
    expect(page().querySelector('.status-degraded')?.textContent).toBe('degraded');
    expect(page().querySelector('.facts')?.textContent).toContain('7');

    // Changes that are not saved yet are kept.
    await update(() => tabs()[0].click());
    expect(panel().hidden).toBe(false);
    expect(field().value).toBe('b');
    expect(nodes()).toEqual([]);
  });

  it('has a tab for the users, but not on other pages', async () => {
    const { element, request, update } = await open();
    const report1 = report(health());
    report1.nodes[0].modules['users'] = { name: 'Users', status: 'healthy', details: null };
    await update(() => request().flush(report1));
    await update(() => TestBed.inject(Router).navigateByUrl('/modules/users'));
    await update(() => http.expectOne('/v1/admin/configuration').flush([]));
    const user = { id: 'u1', email: 'a@example.org', name: null, added: '2026-01-31T12:00:00Z' };
    await update(() => http.expectOne('/v1/users/admin/accounts').flush([user]));
    const panel = () => element.querySelector<HTMLElement>('blcks-users-panel');
    const tabs = () => [...element.querySelectorAll<HTMLAnchorElement>('.nav-link')];
    expect(tabs().map((tab) => tab.textContent.trim())).toEqual(['Users', 'Status']);
    expect(panel()!.hidden).toBe(false);
    expect(panel()!.textContent).toContain('a@example.org');
    expect(element.querySelector('.module-name')).toBeNull();
    await update(() => tabs()[1].click());
    expect(panel()!.hidden).toBe(true);
    expect(element.querySelector('.module-name')?.textContent.trim()).toBe('node1');

    await update(() => TestBed.inject(Router).navigateByUrl('/modules/cluster'));
    expect(panel()).toBeNull();
  });

  it('module_8: shows a module that is off, and only the switch on its page', async () => {
    const { element, page, request, update } = await open();
    const other = status('node2', 'healthy');
    const module = { name: 'test', status: 'healthy' as const, enabled: false, details: null };
    other.modules = { test: module };
    const outdated = status('node3', 'healthy', { error: 'not connected' });
    outdated.modules = { test: module };
    await update(() => request().flush(report(health(), [other, outdated])));
    const entry = () => element.querySelector<HTMLElement>('[href="/modules/test"]')!;
    expect(entry().querySelector('.status-stopped')?.textContent).toBe('off');
    expect(element.querySelectorAll('[aria-label=Modules] .status')).toHaveLength(1);
    const rows = [...page().querySelectorAll('.module')].slice(-2);
    const labels = rows.map((row) => row.querySelector('.dot')!.textContent.trim());
    expect(labels).toEqual(['off', 'last known: off']);
    expect(rows[0].querySelector('.status-stopped')?.textContent).toBe('off');

    // Also with the address of another tab.
    await update(() => void TestBed.inject(Router).navigateByUrl('/modules/test?tab=status'));
    const settings = {
      id: 'test',
      path: 'test',
      name: 'test',
      description: 'A test.',
      enabled: { name: 'enabled', label: 'On', description: '', type: 'switch', default: false },
      settings: [],
    };
    await update(() => http.expectOne('/v1/admin/configuration').flush([settings]));
    const values = (enabled: boolean) => ({ values: { enabled }, secrets: {} });
    await update(() => http.expectOne('/v1/test/admin/configuration').flush(values(false)));
    const shown = element.querySelector('blcks-module')!;
    expect(shown.querySelectorAll('.nav-link')).toHaveLength(0);
    expect(shown.querySelector('[aria-label=Status]')).toBeNull();
    expect(shown.querySelector<HTMLElement>('blcks-settings-panel')!.hidden).toBe(false);

    await update(() => shown.querySelector<HTMLElement>('[role=switch]')!.click());
    await update(() => shown.querySelector<HTMLElement>('[type=submit]')!.click());
    await update(() => http.expectOne('/v1/test/admin/configuration').flush(values(true)));
    // At once, not only with the next health.
    expect(shown.querySelectorAll('.nav-link')).toHaveLength(2);
  });

  it('tells if there is no such module', async () => {
    const { element, request, update } = await open();
    await update(() => void TestBed.inject(Router).navigateByUrl('/modules/missing'));
    const page = () => element.querySelector('blcks-module')!;
    expect(page().textContent).toContain('Loading');
    await update(() => request().flush(report(health())));
    expect(page().textContent).toContain('No node has a module with this address.');
    http.expectNone('/v1/admin/configuration');
  });
});
