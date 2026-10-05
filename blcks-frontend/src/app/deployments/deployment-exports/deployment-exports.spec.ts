import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { DeploymentExports, ExportsSource } from './deployment-exports';
import { DeploymentResponse, TakeoutResponse } from '../../api';
import { pageOf } from '../../shared/testing/paged';

const SERVICE = 'service-1';

const STAGING_DEPLOYMENT = 'deployment-staging';
const PRODUCTION_DEPLOYMENT = 'deployment-production';

const DESCRIPTION =
  'Take the data out as a zip archive. Preparing one takes a while; the archive is deleted after a few days.';

function takeout(overrides: Partial<TakeoutResponse> = {}): TakeoutResponse {
  return {
    id: 'takeout-1',
    resourceId: 'tko-abc123',
    deployment: STAGING_DEPLOYMENT,
    service: SERVICE,
    serviceName: 'blog',
    environment: 'environment-staging',
    environmentName: 'staging',
    status: 'finished',
    statusTone: 'ok',
    sizeBytes: 3579139,
    created: '2026-08-18T10:00:00Z',
    finished: '2026-08-18T10:01:00Z',
    expires: '2026-08-25T10:01:00Z',
    ...overrides,
  };
}

function deployment(id: string, environment: string, name: string): DeploymentResponse {
  return {
    id,
    resourceId: `dep-${name}`,
    service: {
      id: SERVICE,
      name: 'blog',
      type: 'postgresql-standalone',
      capabilities: {
        requiresServer: false,
        supportsTakeout: true,
        supportsHealthCheck: false,
        supportsSecretRotation: false,
      },
    },
    environment: { id: environment, name, tenant: 'acme' },
    version: 1,
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-01T10:00:00Z',
  } as DeploymentResponse;
}

const ENVIRONMENTS = [
  deployment(PRODUCTION_DEPLOYMENT, 'environment-production', 'production'),
  deployment(STAGING_DEPLOYMENT, 'environment-staging', 'staging'),
];

function menuItems(el: HTMLElement): HTMLButtonElement[] {
  return [...el.querySelectorAll<HTMLButtonElement>('.dropdown-menu .dropdown-item')];
}

describe('DeploymentExports', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DeploymentExports],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function flushList(takeouts: TakeoutResponse[]): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/takeouts'))
      .flush(pageOf(takeouts));
  }

  function flushEnvironments(deployments: DeploymentResponse[] = ENVIRONMENTS): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(pageOf(deployments));
  }

  function render(source: ExportsSource, respond: () => void) {
    const fixture = TestBed.createComponent(DeploymentExports);
    fixture.componentRef.setInput('source', source);
    fixture.detectChanges();
    respond();
    fixture.detectChanges();
    return fixture;
  }

  const service: ExportsSource = { kind: 'service', serviceId: SERVICE };
  const deploymentSource: ExportsSource = {
    kind: 'deployment',
    deploymentId: STAGING_DEPLOYMENT,
  };

  function serviceElement(takeouts: TakeoutResponse[]): HTMLElement {
    return render(service, () => {
      flushEnvironments();
      flushList(takeouts);
    }).nativeElement as HTMLElement;
  }

  it('says what an export holds', () => {
    expect(serviceElement([]).textContent).toContain(DESCRIPTION);
  });

  it('lists the exports of the environment that is picked', () => {
    const fixture = render(service, () => {
      flushEnvironments();
      const request = httpTesting.expectOne((req) => req.url.endsWith('/takeouts'));
      expect(request.request.params.get('service')).toBe(SERVICE);
      expect(request.request.params.get('environment')).toBe('environment-production');
      expect(request.request.params.has('deployment')).toBe(false);
      request.flush(
        pageOf([
          takeout({
            deployment: PRODUCTION_DEPLOYMENT,
            environment: 'environment-production',
            environmentName: 'production',
          }),
        ]),
      );
    });

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('tko-abc123');
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('finished');
    expect(el.textContent).toContain('3.6 MB');
    expect(el.textContent).toContain('Download');

    expect(el.querySelector('blcks-environment-picker')).not.toBeNull();
    expect(el.querySelector('thead')?.textContent).not.toContain('Environment');
  });

  it('reads the exports again when the reader picks another environment', () => {
    const fixture = render(service, () => {
      flushEnvironments();
      flushList([]);
    });
    const el = fixture.nativeElement as HTMLElement;

    const select = el.querySelector('blcks-environment-picker select') as HTMLSelectElement;
    select.value = 'environment-staging';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    const request = httpTesting.expectOne((req) => req.url.endsWith('/takeouts'));
    expect(request.request.params.get('environment')).toBe('environment-staging');
    request.flush(pageOf([takeout()]));
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('tko-abc123');
  });

  it('names the environments in the button, and exports the one that is chosen', () => {
    const fixture = render(service, () => {
      flushEnvironments();
      flushList([]);
    });
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('.dropdown-menu.show')).toBeNull();
    el.querySelector<HTMLButtonElement>('.dropdown-toggle')!.click();
    fixture.detectChanges();

    const items = menuItems(el).map((item) => item.textContent?.trim());
    expect(items).toEqual(['production', 'staging']);

    menuItems(el)[1].click();
    fixture.detectChanges();

    expect(el.querySelector('.dropdown-menu.show')).toBeNull();

    const create = httpTesting.expectOne(
      (req) => req.method === 'POST' && req.url.endsWith('/takeouts'),
    );
    expect(create.request.body).toEqual({ deployment: STAGING_DEPLOYMENT });
    create.flush(takeout({ status: 'created', statusTone: 'working', sizeBytes: undefined }));
    flushList([takeout({ status: 'created', statusTone: 'working', sizeBytes: undefined })]);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('tko-abc123');
  });

  it('reads and exports only the one deployment a deployment page names', () => {
    const fixture = render(deploymentSource, () => {
      const request = httpTesting.expectOne((req) => req.url.endsWith('/takeouts'));
      expect(request.request.params.get('deployment')).toBe(STAGING_DEPLOYMENT);
      expect(request.request.params.has('service')).toBe(false);
      request.flush(pageOf([takeout()]));
    });
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('.dropdown-toggle')).toBeNull();
    expect(el.textContent).not.toContain('staging');
    expect(el.querySelector('tbody td:nth-child(2)')?.textContent).toContain('finished');
    expect(el.querySelector('blcks-environment-picker')).toBeNull();

    el.querySelector<HTMLButtonElement>('[data-testid="takeout-action"]')!.click();
    const create = httpTesting.expectOne((req) => req.method === 'POST');
    expect(create.request.body).toEqual({ deployment: STAGING_DEPLOYMENT });
  });

  it('withdraws only the entry of the environment that is already exporting', () => {
    const fixture = render(service, () => {
      flushEnvironments();
      flushList([takeout({ status: 'running', statusTone: 'working', sizeBytes: undefined })]);
    });
    const el = fixture.nativeElement as HTMLElement;

    el.querySelector<HTMLButtonElement>('.dropdown-toggle')!.click();
    fixture.detectChanges();

    expect(el.querySelector<HTMLButtonElement>('.dropdown-toggle')?.disabled).toBe(false);
    expect(menuItems(el).map((item) => item.disabled)).toEqual([false, true]);
  });

  it('closes the environment menu on a click outside it', () => {
    const fixture = render(service, () => {
      flushEnvironments();
      flushList([]);
    });
    const el = fixture.nativeElement as HTMLElement;

    el.querySelector<HTMLButtonElement>('.dropdown-toggle')!.click();
    fixture.detectChanges();
    expect(el.querySelector('.dropdown-menu.show')).not.toBeNull();

    document.body.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    fixture.detectChanges();

    expect(el.querySelector('.dropdown-menu.show')).toBeNull();
  });

  it('shows an empty state when the service was never exported', () => {
    expect(serviceElement([]).textContent).toContain('No takeouts yet');
  });

  it('says there is nothing to export while the service runs nowhere', () => {
    const el = render(service, () => {
      flushEnvironments([]);
      flushList([]);
    }).nativeElement as HTMLElement;

    expect(el.textContent).toContain('Not deployed anywhere yet');
    expect(el.querySelector('.dropdown-toggle')).toBeNull();
    expect(el.querySelector('[data-testid="takeout-action"]')).toBeNull();
  });

  it('shows an error state when the exports cannot be loaded', () => {
    const el = render(service, () => {
      flushEnvironments();
      httpTesting
        .expectOne((req) => req.url.endsWith('/takeouts'))
        .flush('nope', { status: 500, statusText: 'Server Error' });
    }).nativeElement as HTMLElement;

    expect(el.textContent).toContain('Could not load the takeouts');
  });

  it('offers no download while an export is still running', () => {
    const el = serviceElement([
      { ...takeout({ status: 'running', statusTone: 'working' }), sizeBytes: null } as never,
    ]);

    expect(el.querySelector('.status-text-provisioning')?.textContent).toContain('running');
    expect(el.textContent).not.toContain('null');
    expect(el.querySelector('tbody td:nth-child(3)')?.textContent?.trim()).toBe('-');
    expect(el.textContent).not.toContain('Download');
  });

  it('keeps polling a running export after a tick fails', () => {
    vi.useFakeTimers();
    try {
      const running = takeout({ status: 'running', statusTone: 'working' });
      const fixture = render(deploymentSource, () => flushList([running]));
      const el = fixture.nativeElement as HTMLElement;

      vi.advanceTimersByTime(5000);
      httpTesting
        .expectOne((req) => req.method === 'GET' && req.url.endsWith('/takeouts'))
        .flush('down', { status: 503, statusText: 'Service Unavailable' });
      fixture.detectChanges();
      expect(el.querySelector('.alert-danger')).not.toBeNull();

      vi.advanceTimersByTime(5000);
      flushList([takeout()]);
      fixture.detectChanges();
      expect(el.querySelector('.alert-danger')).toBeNull();
      expect(el.textContent).toContain('Download');
    } finally {
      vi.useRealTimers();
    }
  });

  it('reports why an export could not be requested', () => {
    const fixture = render(deploymentSource, () => flushList([]));

    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('[data-testid="takeout-action"]')!
      .click();
    httpTesting
      .expectOne((req) => req.method === 'POST')
      .flush(
        { errors: [{ message: "service type 'java-spring' offers no takeout" }] },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('offers no takeout');
  });

  it('explains a download that arrives too late', () => {
    const fixture = render(deploymentSource, () => flushList([takeout()]));

    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('tbody .btn-outline-secondary')!
      .click();

    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/takeouts/takeout-1'))
      .flush(new Blob(['gone']), { status: 410, statusText: 'Gone' });
    flushList([takeout({ status: 'expired', statusTone: 'unknown' })]);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('archive has expired');
  });
});
