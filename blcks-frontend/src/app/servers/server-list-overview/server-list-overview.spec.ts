import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { ServerListOverview } from './server-list-overview';
import { ServerResponse } from '../../api';
import { pageOf } from '../../shared/testing/paged';

describe('ServerListOverview', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServerListOverview],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(respond: () => void): HTMLElement {
    const fixture = TestBed.createComponent(ServerListOverview);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function flushList(servers: ServerResponse[]): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/servers'))
      .flush(pageOf(servers));
  }

  function server(overrides: Partial<ServerResponse> = {}): ServerResponse {
    return {
      id: '1',
      resourceId: 'abc123',
      name: 'web-1',
      serverType: 'CX23',
      providerName: 'hetzner-cloud-shared',
      providerType: 'hetzner-cloud',
      cpus: 2,
      memory: 4096,
      diskSize: 40,
      diskType: 'nvme',
      status: 'idle',
      statusTone: 'ok',
      health: 'healthy',
      ...overrides,
    };
  }

  it('lists the servers with their type, status and health', () => {
    const el = render(() => flushList([server()]));

    expect(el.textContent).toContain('Servers');
    expect(el.textContent).toContain('1 server');
    expect(el.querySelector('a[href="/servers/1"]')?.textContent).toContain('web-1');
    expect(el.textContent).toContain('CX23');
    expect(el.textContent).toContain('idle');
    expect(el.textContent).toContain('healthy');
  });

  it('counts what it lists', () => {
    const el = render(() => flushList([server(), server({ id: '2', name: 'db-1' })]));
    expect(el.textContent).toContain('2 servers');
  });

  it('shows an empty state when there are no servers', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No servers yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .expectOne((req) => req.url.endsWith('/servers'))
        .flush('nope', { status: 500, statusText: 'Server Error' }),
    );
    expect(el.textContent).toContain('Could not load servers');
  });
});
