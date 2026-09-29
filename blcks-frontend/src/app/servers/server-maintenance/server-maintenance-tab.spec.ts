import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { ServerMaintenanceTab } from './server-maintenance-tab';
import { ServerMaintenanceResponse } from '../../api';

/** The kernels of a checked server, and what each state without them says. */
describe('ServerMaintenanceTab', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServerMaintenanceTab],
      providers: [
        provideHttpClient(),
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

  it('shows the current and the expected kernel and when the server was checked', () => {
    const el = render((request) => request.flush(checked()));

    expect(el.textContent).toContain('Current kernel');
    expect(el.textContent).toContain('Expected kernel');
    expect(el.querySelectorAll('dd.font-mono')[0].textContent).toContain('6.1.0-18-amd64');
    expect(el.textContent).toContain('Checked');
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

    expect(el.querySelector('.alert-warning')?.textContent).toContain('Reboot required');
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
});
