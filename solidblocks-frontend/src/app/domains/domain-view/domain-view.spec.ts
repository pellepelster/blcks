import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { DomainView } from './domain-view';

describe('DomainView', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DomainView],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: '1' }) } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(respond: () => void): HTMLElement {
    const fixture = TestBed.createComponent(DomainView);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders the loaded domain', () => {
    const el = render(() =>
      httpTesting
        .expectOne((req) => req.method === 'GET' && req.url.endsWith('/domains/1'))
        .flush({
          id: '1',
          name: 'example.com',
          status: 'ok',
          health: 'healthy',
          created: '2026-08-09T10:00:00Z',
          updated: '2026-08-09T11:00:00Z',
        }),
    );
    expect(el.textContent).toContain('example.com');
    expect(el.textContent).toContain('Created');
    expect(el.textContent).toContain('Updated');
    expect(el.querySelector('.status-text-running')?.textContent).toContain('ok');
    expect(el.textContent).toContain('healthy');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .expectOne((req) => req.url.endsWith('/domains/1'))
        .flush('nope', { status: 404, statusText: 'Not Found' }),
    );
    expect(el.textContent).toContain('Could not load the domain');
  });
});
