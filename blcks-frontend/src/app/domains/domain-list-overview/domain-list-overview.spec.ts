import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { DomainListOverview } from './domain-list-overview';
import { DomainResponse } from '../../api';
import { pageOf } from '../../shared/testing/paged';

describe('DomainListOverview', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DomainListOverview],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(respond: () => void): HTMLElement {
    const fixture = TestBed.createComponent(DomainListOverview);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function flushList(domains: DomainResponse[]): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/domains'))
      .flush(pageOf(domains));
  }

  it('lists the domains with status and health', () => {
    const el = render(() =>
      flushList([
        {
          id: '1',
          resourceId: '1aaaaaaaaaaa',
          name: 'example.com',
          status: 'ok',
          statusTone: 'ok',
          health: 'healthy',
          created: '2026-08-09T10:00:00Z',
        },
      ]),
    );

    expect(el.textContent).toContain('Domains');
    expect(el.textContent).toContain('1 domain');
    expect(el.querySelector('a[href="/domains/1"]')?.textContent).toContain('example.com');
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('ok');
    expect(el.textContent).toContain('healthy');
  });

  it('shows an empty state when there are no domains', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No domains yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .expectOne((req) => req.url.endsWith('/domains'))
        .flush('nope', { status: 500, statusText: 'Server Error' }),
    );
    expect(el.textContent).toContain('Could not load domains');
  });
});
