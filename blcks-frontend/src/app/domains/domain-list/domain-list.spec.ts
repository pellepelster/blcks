import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { DomainList } from './domain-list';
import { DomainResponse } from '../../api';
import { pageOf } from '../../shared/testing/paged';

describe('DomainList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DomainList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(respond: () => void): HTMLElement {
    const fixture = TestBed.createComponent(DomainList);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function flushList(domains: DomainResponse[]): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/domains'))
      .flush(pageOf(domains));
  }

  it('lists the domains returned by the API', () => {
    const el = render(() =>
      flushList([
        {
          id: '1',
          resourceId: '1aaaaaaaaaaa',
          name: 'example.com',
          status: 'idle',
          statusTone: 'ok',
          health: 'healthy',
          verified: '2026-08-09T12:00:00Z',
          created: '2026-08-09T10:00:00Z',
        },
        {
          id: '2',
          resourceId: '2aaaaaaaaaaa',
          name: 'other.example.org',
          status: 'unknown',
          statusTone: 'unknown',
          health: 'unknown',
          created: '2026-08-09T11:00:00Z',
        },
      ]),
    );
    expect(el.textContent).toContain('example.com');
    expect(el.textContent).toContain('other.example.org');
    // a domain is pending until the account proves the name
    const verification = el.querySelectorAll('.verification-cell');
    expect(verification[0].textContent).toContain('Verified');
    expect(verification[1].textContent).toContain('Pending');
    // The subtitle explains what domains are for; it does not count the rows.
    expect(el.querySelector('.page-subtitle')?.textContent).toContain(
      'Here you connect your own domains',
    );
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('idle');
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
