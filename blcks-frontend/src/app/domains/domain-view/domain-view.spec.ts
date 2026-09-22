import { TestBed } from '@angular/core/testing';
import { provideRouter, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { domainsRoutes } from '../domains.routes';

describe('DomainView', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
        // mirrors the app's router setup: tab children inherit :id from the parent
        provideRouter(
          [{ path: 'domains', children: domainsRoutes }],
          withRouterConfig({ paramsInheritanceStrategy: 'always' }),
        ),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function flushDomain(): void {
    // the shell and the configuration tab child each load the domain
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/domains/1'))
      .forEach((req) =>
        req.flush({
          id: '1',
          name: 'example.com',
          status: 'idle',
          statusTone: 'ok',
          health: 'healthy',
          created: '2026-08-09T10:00:00Z',
          updated: '2026-08-09T11:00:00Z',
        }),
      );
  }

  it('shows title, summary and tabs, redirecting to the configuration tab', async () => {
    const harness = await RouterTestingHarness.create('/domains/1');

    flushDomain();
    harness.detectChanges();
    // the tab nav only renders once the domain is loaded, so routerLinkActive
    // marks the active tab in a later change detection round
    await harness.fixture.whenStable();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('example.com');
    expect(el.textContent).toContain('Created');
    expect(el.textContent).toContain('Updated');
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('idle');
    expect(el.querySelectorAll('.tab-nav .nav-link')).toHaveLength(2);
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Configuration');
    expect(el.textContent).toContain('The domain name cannot be changed later');
  });

  it('renders the DNS verification on the verify tab', async () => {
    const harness = await RouterTestingHarness.create('/domains/1/verify');

    flushDomain();
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/domains/1/verify'))
      .flush({
        entries: [
          {
            type: 'TXT',
            name: '_blcks-verification.example.com',
            expectedValue: 'blcks-verification=0123',
            health: 'MISSING',
            actualValues: [],
          },
          {
            type: 'A',
            name: 'example.com',
            expectedValue: '192.0.2.1',
            health: 'MISSING',
            actualValues: [],
          },
          {
            type: 'AAAA',
            name: 'example.com',
            expectedValue: '2001:db8::1',
            health: 'MISSING',
            actualValues: [],
          },
        ],
      });
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Verify');
    expect(el.textContent).toContain('blcks-verification=0123');
    expect(el.textContent).toContain('192.0.2.1');
    expect(el.textContent).toContain('2001:db8::1');
    // the domain is pending, and its records are missing
    expect(el.querySelector('.verification-state')?.textContent).toContain('Pending');
    expect(el.querySelector('tbody .status-text-failed')?.textContent).toContain('missing');
  });

  it('shows an error state when the domain request fails', async () => {
    const harness = await RouterTestingHarness.create('/domains/1');

    httpTesting
      .match((req) => req.url.endsWith('/domains/1'))
      .forEach((req) => req.flush('nope', { status: 404, statusText: 'Not Found' }));
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Could not load the domain');
    // the header and the tabs stay, so the reader can still leave through them
    const chrome = harness.fixture.nativeElement as HTMLElement;
    expect(chrome.querySelector('.page-subtitle')?.textContent).toContain(
      'This domain points at one service',
    );
    expect(
      Array.from(chrome.querySelectorAll('.tab-nav .nav-link')).map((tab) =>
        tab.textContent?.trim(),
      ),
    ).toEqual(['Configuration', 'Verify']);
  });
});
