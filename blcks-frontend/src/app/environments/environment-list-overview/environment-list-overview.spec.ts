import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { EnvironmentListOverview } from './environment-list-overview';
import { EnvironmentResponse } from '../../api';

describe('EnvironmentListOverview', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EnvironmentListOverview],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(respond: () => void): HTMLElement {
    const fixture = TestBed.createComponent(EnvironmentListOverview);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function flushList(environments: EnvironmentResponse[]): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/environments'))
      .flush(environments);
  }

  function environment(overrides: Partial<EnvironmentResponse> = {}): EnvironmentResponse {
    return {
      id: '1',
      resourceId: 'abc123',
      name: 'default',
      publicDefault: true,
      status: 'idle',
      statusTone: 'ok',
      health: 'healthy',
      created: '2026-08-09T10:00:00Z',
      ...overrides,
    };
  }

  it('lists the environments with their status and health', () => {
    const el = render(() => flushList([environment()]));

    expect(el.textContent).toContain('Environments');
    expect(el.textContent).toContain('1 environment');
    expect(el.querySelector('a[href="/environments/1"]')?.textContent).toContain('default');
    expect(el.textContent).toContain('healthy');
  });

  it('offers the way to a new environment', () => {
    const el = render(() => flushList([environment()]));
    expect(el.querySelector('a[href="/environments/add"]')?.textContent).toContain(
      'Create environment',
    );
  });

  it('counts what it lists', () => {
    const el = render(() => flushList([environment(), environment({ id: '2', name: 'staging' })]));
    expect(el.textContent).toContain('2 environments');
  });

  it('shows an empty state when there are no environments', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No environments yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .expectOne((req) => req.url.endsWith('/environments'))
        .flush('nope', { status: 500, statusText: 'Server Error' }),
    );
    expect(el.textContent).toContain('Could not load environments');
  });
});
