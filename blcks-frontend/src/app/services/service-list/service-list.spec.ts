import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { ServiceList } from './service-list';
import { ServiceResponse } from '../../api';
import { pageOf } from '../../shared/testing/paged';

function service(overrides: Partial<ServiceResponse>): ServiceResponse {
  return {
    id: '1',
    name: 'site',
    type: 'pages',
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    environmentStatus: [],
    ...overrides,
  } as ServiceResponse;
}

describe('ServiceList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServiceList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(respond: () => void): HTMLElement {
    const fixture = TestBed.createComponent(ServiceList);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function flushList(services: ServiceResponse[]): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush(pageOf(services));
  }

  // the column names the environments each service runs in: the service entity's own status and
  // health are written `ok` and `healthy` for every service whatever runs
  it('lists every service with its type and the environments it runs in', () => {
    const el = render(() =>
      flushList([
        service({
          id: '1',
          name: 'site',
          type: 'pages',
          environmentStatus: [
            {
              deployment: 'dep-1',
              environment: { id: 'env-1', resourceId: 'env0000000001', name: 'default' },
              version: 1,
              status: 'idle',
              statusTone: 'ok',
              health: 'not_checked',
              healthTimestamp: '2026-08-09T11:00:00Z',
              statusTimestamp: '2026-08-09T11:00:00Z',
            },
          ],
        }),
        service({ id: '2', name: 'api', type: 'java-spring' }),
      ]),
    );

    expect(el.textContent).toContain('site');
    expect(el.textContent).toContain('api');
    // the type is named the way a reader knows it, not by the id that addresses its routes
    expect(el.textContent).toContain('Java Spring');
    expect(el.textContent).not.toContain('java-spring');

    const chips = [...el.querySelectorAll('.env-chips .status')];
    expect(chips.map((chip) => chip.textContent?.trim())).toEqual(['default']);
    // a page takes no health readings and has nothing to do: grey, since green is health's alone
    expect(chips[0].className).toContain('status-stopped');
    // the second service runs nowhere, which the row says rather than showing a green word
    expect(el.textContent).toContain('Not deployed anywhere yet');
  });

  it('links a service to the view of its own type', () => {
    const el = render(() => flushList([service({ id: '7', name: 'api', type: 'java-spring' })]));

    expect(el.querySelector('a[href="/services/java-spring/7"]')?.textContent).toContain('api');
  });

  it('offers to create a service', () => {
    const el = render(() => flushList([]));

    expect(el.querySelector('a[href="/services/create"]')?.textContent).toContain(
      '+ Create service',
    );
  });

  it('shows an empty state when there are no services', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No services yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .expectOne((req) => req.url.endsWith('/services'))
        .flush('nope', { status: 500, statusText: 'Server Error' }),
    );
    expect(el.textContent).toContain('Could not load services');
  });
});
