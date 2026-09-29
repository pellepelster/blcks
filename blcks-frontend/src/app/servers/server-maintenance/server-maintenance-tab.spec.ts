import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { ServerMaintenanceTab } from './server-maintenance-tab';
import { ServerMaintenanceResponse } from '../../api';
import { ServerStore } from '../server-store';

/** The kernels of a checked server, and what each state without them says. */
describe('ServerMaintenanceTab', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServerMaintenanceTab],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        // the view's store, of which the tab reads the environment of the server
        {
          provide: ServerStore,
          useValue: { server: { value: signal({ environmentId: 'env1' }) } },
        },
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'srv1' }), data: {} } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpTesting.verify());

  function checked(overrides: Partial<ServerMaintenanceResponse> = {}): ServerMaintenanceResponse {
    return {
      checked: true,
      checkedAt: '2026-09-29T06:41:12Z',
      status: ServerMaintenanceResponse.StatusEnum.Checked,
      kernel: { current: '6.1.0-18-amd64', expected: '6.1.0-18-amd64', state: 'CURRENT' },
      services: [],
      restarting: false,
      canTrigger: false,
      ...overrides,
    };
  }

  function render(answer: (request: ReturnType<HttpTestingController['expectOne']>) => void) {
    const fixture = TestBed.createComponent(ServerMaintenanceTab);
    fixture.detectChanges();
    const request = httpTesting.expectOne((req) => req.url.endsWith('/servers/srv1/maintenance'));
    answer(request);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the current and the expected kernel', () => {
    const el = render((request) => request.flush(checked()));

    expect(el.textContent).toContain('Current kernel');
    expect(el.textContent).toContain('Expected kernel');
    expect(el.querySelectorAll('dd.font-mono')[0].textContent).toContain('6.1.0-18-amd64');
    // when the server was checked is not shown
    expect(el.textContent).not.toContain('Checked');
    expect(el.querySelector('.alert-warning')).toBeNull();
  });

  it('says a reboot is required beside the two kernels', () => {
    const el = render((request) =>
      request.flush(
        checked({
          status: ServerMaintenanceResponse.StatusEnum.RebootRequired,
          kernel: {
            current: '6.1.0-18-amd64',
            expected: '6.1.0-21-amd64',
            state: 'VERSION_UPGRADE',
          },
        }),
      ),
    );

    expect(el.querySelector('.alert-warning')?.textContent).toContain(
      'pending updates that require a reboot',
    );
    const values = Array.from(el.querySelectorAll('dd.font-mono')).map((dd) =>
      dd.textContent?.trim(),
    );
    expect(values).toEqual(['6.1.0-18-amd64', '6.1.0-21-amd64']);
  });

  it('says a server that was not checked yet was not checked', () => {
    const el = render((request) => request.flush({ checked: false, services: [] }));

    expect(el.textContent).toContain('The server was not checked yet');
    expect(el.querySelector('dl')).toBeNull();
  });

  it('says a server without needrestart cannot be checked', () => {
    const el = render((request) =>
      request.flush(
        checked({ status: ServerMaintenanceResponse.StatusEnum.NotInstalled, kernel: undefined }),
      ),
    );

    expect(el.textContent).toContain('needrestart is not installed');
    expect(el.querySelector('dl')).toBeNull();
  });

  it('says the last check failed', () => {
    const el = render((request) =>
      request.flush(
        checked({ status: ServerMaintenanceResponse.StatusEnum.Failed, kernel: undefined }),
      ),
    );

    expect(el.querySelector('.alert-danger')?.textContent).toContain(
      'The last check of the server failed',
    );
  });

  it('names what failed when the read fails', () => {
    const el = render((request) =>
      request.flush('boom', { status: 500, statusText: 'Server Error' }),
    );

    expect(el.querySelector('.alert-danger')?.textContent).toContain(
      'Could not load the maintenance state',
    );
  });
  function create(answer: ServerMaintenanceResponse) {
    const fixture = TestBed.createComponent(ServerMaintenanceTab);
    fixture.detectChanges();
    httpTesting.expectOne((req) => req.url.endsWith('/servers/srv1/maintenance')).flush(answer);
    fixture.detectChanges();
    return fixture;
  }

  const rebootRequired = () =>
    checked({
      status: ServerMaintenanceResponse.StatusEnum.RebootRequired,
      kernel: { current: '6.1.0-18-amd64', expected: '6.1.0-20-amd64', state: 'VERSION_UPGRADE' },
    });

  // only the backend knows whether a window restarts the server on its own
  it('offers the trigger only when the backend says it can be triggered', () => {
    const without = create(rebootRequired());
    expect(without.nativeElement.querySelector('[data-maintenance-trigger]')).toBeNull();

    const withTrigger = create({ ...rebootRequired(), canTrigger: true });
    expect(withTrigger.nativeElement.querySelector('[data-maintenance-trigger]')).not.toBeNull();
  });

  it('requests the restart and says so', () => {
    const fixture = create({ ...rebootRequired(), canTrigger: true });
    const el = fixture.nativeElement as HTMLElement;

    el.querySelector<HTMLButtonElement>('[data-maintenance-trigger]')!.click();
    httpTesting
      .expectOne(
        (req) => req.method === 'POST' && req.url.endsWith('/servers/srv1/maintenance/trigger'),
      )
      .flush({ ...rebootRequired(), canTrigger: true });
    fixture.detectChanges();

    expect(el.querySelector('[data-maintenance-trigger]')).toBeNull();
    expect(el.querySelector('[data-maintenance-triggered]')?.textContent).toContain(
      'Restart requested',
    );
  });

  it('shows why a restart was refused', () => {
    const fixture = create({ ...rebootRequired(), canTrigger: true });
    const el = fixture.nativeElement as HTMLElement;

    el.querySelector<HTMLButtonElement>('[data-maintenance-trigger]')!.click();
    httpTesting
      .expectOne((req) => req.method === 'POST')
      .flush(
        { errors: [{ code: 'REJECTED', field: '', message: 'the server needs no restart' }] },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect(el.textContent).toContain('the server needs no restart');
    expect(el.querySelector('[data-maintenance-trigger]')).not.toBeNull();
  });

  it('says in the reboot message when the next maintenance window restarts the server', () => {
    const nextWindow = { start: '2026-10-04T02:00:00Z', end: '2026-10-04T04:00:00Z' };
    const fixture = create({ ...rebootRequired(), nextWindow });

    const alert = fixture.nativeElement.querySelector('.alert-warning') as HTMLElement;
    expect(alert.textContent).toContain('pending updates that require a reboot');
    expect(alert.querySelector('[data-maintenance-next-window]')?.textContent).toContain(
      'next maintenance window',
    );
  });

  // without a pending reboot there is nothing for the window to do, so it is not shown
  it('does not show the next window of a server that needs no reboot', () => {
    const nextWindow = { start: '2026-10-04T02:00:00Z', end: '2026-10-04T04:00:00Z' };
    const fixture = create(checked({ nextWindow }));

    expect(fixture.nativeElement.querySelector('[data-maintenance-next-window]')).toBeNull();
  });

  it('says a server is being restarted', () => {
    const fixture = create(checked({ restarting: true }));

    expect(fixture.nativeElement.querySelector('[data-maintenance-restarting]')).not.toBeNull();
  });
  it('links to the maintenance window of the environment when it has none', () => {
    const fixture = create(rebootRequired());

    const link = fixture.nativeElement.querySelector(
      '[data-maintenance-window-link]',
    ) as HTMLAnchorElement;
    expect(link.getAttribute('href')).toBe('/environments/env1/maintenance-window');
    expect(fixture.nativeElement.querySelector('.alert-warning')?.textContent).toContain(
      'trigger the reboot manually',
    );
  });
});
