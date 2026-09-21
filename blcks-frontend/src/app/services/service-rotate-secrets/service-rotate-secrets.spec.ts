import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { ServiceRotateSecrets } from './service-rotate-secrets';
import { pageOf } from '../../shared/testing/paged';

const ENVIRONMENTS = [
  { id: 'env-prod', resourceId: 'prod', name: 'prod', publicDefault: false },
  { id: 'env-dev', resourceId: 'dev', name: 'dev', publicDefault: false },
  { id: 'env-staging', resourceId: 'staging', name: 'staging', publicDefault: false },
];

/** One deployment of the service under test, at [version] in [environment]. */
function deployment(
  environment: string,
  version: number,
  extra: { supersededBy?: string; deleted?: string } = {},
) {
  return {
    id: `dep-${environment}-${version}`,
    resourceId: `dep-${environment}-${version}`,
    service: { id: 'service-1', name: 'orders', type: 'postgresql-standalone' },
    environment: { id: `env-${environment}`, name: environment, tenant: 'tenant-1' },
    version,
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    ...extra,
  };
}

describe('ServiceRotateSecrets', () => {
  let httpTesting: HttpTestingController;
  let fixture: ComponentFixture<ServiceRotateSecrets>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServiceRotateSecrets],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(serviceType = 'postgresql-standalone'): HTMLElement {
    fixture = TestBed.createComponent(ServiceRotateSecrets);
    fixture.componentRef.setInput('serviceId', 'service-1');
    fixture.componentRef.setInput('serviceName', 'orders');
    fixture.componentRef.setInput('serviceType', serviceType);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  /** Opens the environment menu and answers the two reads it makes. */
  function open(deployments: unknown[], serviceType = 'postgresql-standalone'): HTMLElement {
    const el = render(serviceType);
    button(el, 'Rotate secrets...').click();
    fixture.detectChanges();

    httpTesting.expectOne((req) => req.url.endsWith('/environments')).flush(ENVIRONMENTS);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(pageOf(deployments));
    fixture.detectChanges();
    return el;
  }

  function choose(el: HTMLElement, environment: string): void {
    menuItems(el)
      .find((item) => item.textContent?.includes(environment))!
      .click();
    fixture.detectChanges();
  }

  function menuItems(el: HTMLElement): HTMLButtonElement[] {
    return [...el.querySelectorAll<HTMLButtonElement>('.dropdown-menu .dropdown-item')];
  }

  function entries(el: HTMLElement): string[] {
    return menuItems(el).map((item) =>
      [...item.querySelectorAll('span')].map((part) => part.textContent!.trim()).join(' '),
    );
  }

  function button(el: HTMLElement, text: string): HTMLButtonElement {
    return Array.from(el.querySelectorAll('button')).find((candidate) =>
      candidate.textContent?.includes(text),
    )!;
  }

  /**
   * The confirm button of the dialog. Searched inside the modal, because the toggle that opens
   * the menu carries almost the same words - "Rotate secrets..." - and comes first in the document.
   */
  function confirm(el: HTMLElement): HTMLButtonElement {
    return el.querySelector<HTMLButtonElement>('.modal-footer .btn-danger')!;
  }

  function rotations() {
    return httpTesting.match(
      (req) => req.method === 'POST' && req.url.includes('/rotate-secrets'),
    ) as {
      request: { url: string };
      flush: (body: unknown, options?: { status: number; statusText: string }) => void;
    }[];
  }

  // the button must not cost every reader of a service page two requests
  it('reads nothing until the menu is opened', () => {
    render();

    httpTesting.expectNone(() => true);
  });

  it('names every environment and what the service runs there', () => {
    const el = open([deployment('prod', 3), deployment('staging', 5)]);

    expect(entries(el)).toEqual(['dev never deployed here', 'prod v3', 'staging v5']);
  });

  // the secrets hang off the service/environment pair, which the first deployment makes
  it('withdraws an environment the service has never run in', () => {
    const el = open([deployment('prod', 3)]);

    expect(menuItems(el).map((item) => item.disabled)).toEqual([true, false, true]);
  });

  /**
   * The pair outlives every deployment of it, so a service that was taken down still holds its
   * secrets and can still rotate them.
   */
  it('offers an environment whose deployment is gone', () => {
    const el = open([deployment('prod', 3, { deleted: '2026-08-10T10:00:00Z' })]);

    expect(entries(el)).toContain('prod not running');
    expect(menuItems(el).find((item) => item.textContent?.includes('prod'))!.disabled).toBe(false);
  });

  it('rotates nothing until the confirmation is submitted', () => {
    const el = open([deployment('prod', 3)]);

    choose(el, 'prod');

    expect(rotations().length).toBe(0);
    expect(el.querySelector('.modal')).not.toBeNull();
  });

  it('rotates the environment that was chosen', () => {
    const el = open([deployment('prod', 3), deployment('staging', 5)]);
    choose(el, 'staging');

    confirm(el).click();
    fixture.detectChanges();

    const rotation = rotations();
    expect(rotation.length).toBe(1);
    expect(rotation[0].request.url).toContain('/services/service-1/environments/env-staging/');
  });

  /** The version is the whole point of the answer: nothing is rolled out until it is deployed. */
  it('names the version that carries the new secrets, and says to deploy it', () => {
    const el = open([deployment('prod', 3)]);
    choose(el, 'prod');
    confirm(el).click();
    fixture.detectChanges();

    rotations()[0].flush({ version: 4, secrets: 3 });
    fixture.detectChanges();

    expect(el.querySelector('.modal-body')!.textContent).toContain('Version 4');
    expect(el.querySelector('.modal-body')!.textContent).toContain('Deploy the new version');
  });

  /**
   * A type whose secrets live on its machine keeps running on what it was deployed with; a page
   * publishes through blcks itself, so its old key stops at once. The dialog must not say the
   * first about the second.
   */
  it('says what rotating costs, per type', () => {
    const el = open([deployment('prod', 3)]);
    choose(el, 'prod');

    expect(el.querySelector('.alert-warning')!.textContent).toContain(
      'keeps working until you deploy',
    );
  });

  it('warns that a page stops publishing at once', () => {
    const el = open([deployment('prod', 3)], 'pages');
    choose(el, 'prod');

    expect(el.querySelector('.alert-warning')!.textContent).toContain('stops working immediately');
  });

  it('shows what the backend refused', () => {
    const el = open([deployment('prod', 3)]);
    choose(el, 'prod');
    confirm(el).click();
    fixture.detectChanges();

    rotations()[0].flush(
      {
        errors: [
          {
            code: 'SECRET_ROTATION_NOT_SUPPORTED',
            field: '',
            message: 'service type keeps no secrets of its own',
          },
        ],
      },
      { status: 400, statusText: 'Bad Request' },
    );
    fixture.detectChanges();

    expect(el.querySelector('.alert-danger')!.textContent).toContain('keeps no secrets of its own');
  });
});
