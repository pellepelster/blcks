import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';

import { ServiceConnect } from './service-connect';
import { pageOf } from '../../shared/testing/paged';

const PORT = {
  name: 'postgresql',
  port: 5432,
  title: 'PostgreSQL',
  description: 'The port the instance listens on.',
};

const HTTP_PORT = { name: 'http', port: 8080, title: 'HTTP 8080', description: 'A port.' };

const DEVICE = {
  id: 'device-1',
  name: 'pelle-laptop',
  address: '10.190.0.2',
  publicKey: 'xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=',
  created: '2026-08-31T10:00:00Z',
  lastSeen: '2026-08-31T11:00:00Z',
};

function info(overrides: Record<string, unknown> = {}) {
  return {
    serviceName: 'postgres-1',
    serviceType: 'postgresql-standalone',
    connectable: true,
    ports: [PORT],
    environments: [{ id: 'env-1', name: 'default' }],
    ...overrides,
  };
}

describe('ServiceConnect', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServiceConnect],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: '1' }), data: {} } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpTesting.verify());

  function render(connectInfo: object = info(), devices: object[] = [DEVICE]) {
    const fixture = TestBed.createComponent(ServiceConnect);
    fixture.detectChanges();
    httpTesting.expectOne((req) => req.url.endsWith('/services/1/connect')).flush(connectInfo);
    httpTesting.expectOne((req) => req.url.endsWith('/connect/devices')).flush(pageOf(devices));
    fixture.detectChanges();
    return fixture;
  }

  function text(fixture: ReturnType<typeof render>) {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function click(fixture: ReturnType<typeof render>, selector: string): void {
    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(selector)!.click();
    fixture.detectChanges();
  }

  /** The row's "Remove..." only opens the dialog; the dialog's "Remove" is what sends the request. */
  function confirmRemove(fixture: ReturnType<typeof render>): void {
    click(fixture, 'tbody tr td.text-end button');
    click(fixture, '.modal-footer .btn-danger');
  }

  it('shows the command to run', () => {
    const fixture = render();

    expect(text(fixture)).toContain('blcks-cli connect postgres-1');
  });

  it('names the environment only when the service runs in more than one', () => {
    const fixture = render(
      info({
        environments: [
          { id: 'env-1', name: 'default' },
          { id: 'env-2', name: 'staging' },
        ],
      }),
    );

    // otherwise the CLI would refuse to guess which one
    expect(text(fixture)).toContain('blcks-cli connect --environment default postgres-1');
  });

  // the console used to pick the first one for the reader, in exactly the case where the
  // CLI refuses to - so the one they want was a command they could not get
  it('names the environment the reader picked', () => {
    const fixture = render(
      info({
        environments: [
          { id: 'env-1', name: 'default' },
          { id: 'env-2', name: 'staging' },
        ],
      }),
    );

    const select = (fixture.nativeElement as HTMLElement).querySelector(
      'blcks-environment-picker select',
    ) as HTMLSelectElement;
    expect(Array.from(select.options).map((option) => option.textContent?.trim())).toEqual([
      'default',
      'staging',
    ]);

    select.value = 'env-2';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(text(fixture)).toContain('blcks-cli connect --environment staging postgres-1');
  });

  // The command names the machine the tunnel reaches, so the environment is on screen even where
  // there is nothing to choose; the command itself still omits the flag the CLI can guess.
  it('offers the environment to pick when the service runs in one', () => {
    const fixture = render();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('blcks-environment-picker'),
    ).not.toBeNull();
    expect(text(fixture)).toContain('blcks-cli connect postgres-1');
  });

  it('says so when the service is deployed nowhere, and offers no command', () => {
    const fixture = render(info({ environments: [] }));

    expect(text(fixture)).toContain('Not deployed anywhere yet');
    expect(text(fixture)).not.toContain('blcks-cli connect');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('blcks-environment-picker'),
    ).toBeNull();
  });

  it('lists the ports the service exports', () => {
    const fixture = render();

    expect(text(fixture)).toContain('postgresql');
    expect(text(fixture)).toContain('5432');
  });

  it('says a port has to be picked when the service exports more than one', () => {
    const fixture = render(info({ ports: [PORT, HTTP_PORT] }));

    expect(text(fixture)).toContain('--port');
  });

  it('lists the enrolled devices', () => {
    const fixture = render();

    expect(text(fixture)).toContain('pelle-laptop');
    expect(text(fixture)).toContain('10.190.0.2');
  });

  it('says so when no device is enrolled yet', () => {
    const fixture = render(info(), []);

    expect(text(fixture)).toContain('No devices yet');
    expect((fixture.nativeElement as HTMLElement).querySelector('tbody tr td.text-end')).toBeNull();
  });

  it('asks before a device is removed, and a cancelled ask sends nothing', () => {
    const fixture = render();

    click(fixture, 'tbody tr td.text-end button');

    expect(text(fixture)).toContain('Remove pelle-laptop');
    click(fixture, '.modal-footer .btn-secondary');

    expect((fixture.nativeElement as HTMLElement).querySelector('.modal')).toBeNull();
    httpTesting.expectNone((req) => req.url.endsWith('/connect/devices/device-1'));
    expect(text(fixture)).toContain('pelle-laptop');
  });

  it('removes a device and reloads the list', () => {
    const fixture = render();

    confirmRemove(fixture);

    httpTesting.expectOne((req) => req.url.endsWith('/connect/devices/device-1')).flush(null);
    httpTesting.expectOne((req) => req.url.endsWith('/connect/devices')).flush(pageOf([]));
    fixture.detectChanges();

    expect(text(fixture)).not.toContain('pelle-laptop');
  });

  it("says why a removal was refused, in the backend's words, and keeps the list up", () => {
    const fixture = render();

    confirmRemove(fixture);

    httpTesting
      .expectOne((req) => req.url.endsWith('/connect/devices/device-1'))
      .flush(
        { errors: [{ code: 'IN_USE', field: '', message: 'The device is connected right now.' }] },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect(text(fixture)).toContain('The device is connected right now.');
    // the dialog stays open with the answer, and the read did not fail, so the devices stay on
    // screen rather than being replaced by the message for a list that could not be loaded
    expect((fixture.nativeElement as HTMLElement).querySelector('.modal')).not.toBeNull();
    expect(text(fixture)).toContain('pelle-laptop');
    expect(text(fixture)).not.toContain('Could not load the devices');
  });

  it('falls back to its own words when a refused removal carries no message', () => {
    const fixture = render();

    confirmRemove(fixture);

    httpTesting
      .expectOne((req) => req.url.endsWith('/connect/devices/device-1'))
      .flush(null, { status: 500, statusText: 'error' });
    fixture.detectChanges();

    expect(text(fixture)).toContain('Could not remove the device.');
  });

  it('offers no command for a service type that exports nothing', () => {
    // pages serves through the ingress and owns no machine, so there is nowhere to tunnel to
    const fixture = render(info({ serviceType: 'pages', connectable: false, ports: [] }));

    expect(text(fixture)).not.toContain('blcks-cli connect');
  });

  it('reports a connect info that could not be loaded', () => {
    const fixture = TestBed.createComponent(ServiceConnect);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.url.endsWith('/services/1/connect'))
      .flush(null, { status: 500, statusText: 'error' });
    httpTesting.expectOne((req) => req.url.endsWith('/connect/devices')).flush(pageOf([]));
    fixture.detectChanges();

    expect(text(fixture)).toContain('Could not load');
  });
});
