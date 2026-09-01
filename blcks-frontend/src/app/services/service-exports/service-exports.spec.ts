import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { ServiceExports } from './service-exports';
import { TakeoutResponse } from '../../api';

const SERVICE = 'service-1';

const DESCRIPTION = 'Export everything this service holds.';

function takeout(overrides: Partial<TakeoutResponse> = {}): TakeoutResponse {
  return {
    id: 'takeout-1',
    resourceId: 'tko-abc123',
    deployment: 'deployment-1',
    service: SERVICE,
    serviceName: 'blog',
    status: 'finished',
    statusTone: 'ok',
    sizeBytes: 3579139,
    created: '2026-08-18T10:00:00Z',
    finished: '2026-08-18T10:01:00Z',
    expires: '2026-08-25T10:01:00Z',
    ...overrides,
  };
}

describe('ServiceExports', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServiceExports],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: new Map([['id', SERVICE]]) } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function flushList(takeouts: TakeoutResponse[]): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/takeouts'))
      .flush(takeouts);
  }

  function render(respond: () => void) {
    const fixture = TestBed.createComponent(ServiceExports);
    fixture.componentRef.setInput('description', DESCRIPTION);
    respond();
    fixture.detectChanges();
    return fixture;
  }

  function element(respond: () => void): HTMLElement {
    return render(respond).nativeElement as HTMLElement;
  }

  it('says what the type it is hosted by exports', () => {
    const el = element(() => flushList([]));
    expect(el.textContent).toContain(DESCRIPTION);
  });

  it('lists the exports of the service it is scoped to', () => {
    const el = element(() => {
      const request = httpTesting.expectOne((req) => req.url.endsWith('/takeouts'));
      // the list is service scoped, so a redeploy does not hide older exports
      expect(request.request.params.get('service')).toBe(SERVICE);
      request.flush([takeout()]);
    });

    expect(el.textContent).toContain('tko-abc123');
    expect(el.querySelector('.status-text-running')?.textContent).toContain('finished');
    expect(el.textContent).toContain('3.6 MB');
    expect(el.textContent).toContain('Download');
  });

  it('shows an empty state when the service was never exported', () => {
    const el = element(() => flushList([]));
    expect(el.textContent).toContain('No exports yet');
  });

  it('shows an error state when the exports cannot be loaded', () => {
    const el = element(() =>
      httpTesting
        .expectOne((req) => req.url.endsWith('/takeouts'))
        .flush('nope', { status: 500, statusText: 'Server Error' }),
    );
    expect(el.textContent).toContain('Could not load the exports');
  });

  it('offers no download while an export is still running', () => {
    // the backend sends the absent size as json null, not as an omitted field
    const el = element(() =>
      flushList([
        { ...takeout({ status: 'running', statusTone: 'working' }), sizeBytes: null } as never,
      ]),
    );

    expect(el.querySelector('.status-text-provisioning')?.textContent).toContain('running');
    expect(el.textContent).not.toContain('null');
    expect(el.querySelector('tbody td:nth-child(3)')?.textContent?.trim()).toBe('-');
    expect(el.textContent).not.toContain('Download');
    // and no second one can be requested while that one is on its way
    expect(el.querySelector<HTMLButtonElement>('.btn-primary')?.disabled).toBe(true);
  });

  it('keeps polling a running export after a tick fails', () => {
    vi.useFakeTimers();
    try {
      const running = takeout({ status: 'running', statusTone: 'working' });
      const fixture = render(() => flushList([running]));
      const el = fixture.nativeElement as HTMLElement;

      vi.advanceTimersByTime(5000);
      httpTesting
        .expectOne((req) => req.method === 'GET' && req.url.endsWith('/takeouts'))
        .flush('down', { status: 503, statusText: 'Service Unavailable' });
      fixture.detectChanges();
      expect(el.querySelector('.alert-danger')).not.toBeNull();

      // the next tick still asks, and a good answer clears the error and shows the result
      vi.advanceTimersByTime(5000);
      flushList([takeout()]);
      fixture.detectChanges();
      expect(el.querySelector('.alert-danger')).toBeNull();
      expect(el.textContent).toContain('Download');
    } finally {
      vi.useRealTimers();
    }
  });

  it('requests an export for the service and reloads the list', () => {
    const fixture = render(() => flushList([]));

    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('.btn-primary')!
      .click();

    const create = httpTesting.expectOne(
      (req) => req.method === 'POST' && req.url.endsWith('/takeouts'),
    );
    expect(create.request.body).toEqual({ service: SERVICE });
    create.flush(takeout({ status: 'created', statusTone: 'working', sizeBytes: undefined }));
    flushList([takeout({ status: 'created', statusTone: 'working', sizeBytes: undefined })]);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('tko-abc123');
  });

  it('reports why an export could not be requested', () => {
    const fixture = render(() => flushList([]));

    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('.btn-primary')!
      .click();
    httpTesting
      .expectOne((req) => req.method === 'POST')
      .flush(
        { errors: [{ message: "service type 'pages' cannot export its data" }] },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('cannot export its data');
  });

  it('explains a download that arrives too late', () => {
    const fixture = render(() => flushList([takeout()]));

    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('.btn-secondary')!
      .click();

    // the archive expired between the list and the click; the body is a Blob, so only
    // the status says what happened
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/takeouts/takeout-1'))
      .flush(new Blob(['gone']), { status: 410, statusText: 'Gone' });
    flushList([takeout({ status: 'expired', statusTone: 'unknown' })]);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('archive has expired');
  });
});
