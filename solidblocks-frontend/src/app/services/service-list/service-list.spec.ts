import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { vi } from 'vitest';

import { ServiceList } from './service-list';
import { ServiceResponse } from '../../api';

describe('ServiceList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServiceList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function create(respond: () => void): ComponentFixture<ServiceList> {
    const fixture = TestBed.createComponent(ServiceList);
    respond();
    fixture.detectChanges();
    return fixture;
  }

  function render(respond: () => void): HTMLElement {
    return create(respond).nativeElement as HTMLElement;
  }

  function flushList(services: ServiceResponse[]): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.includes('/services'))
      .forEach((req) => req.flush(services));
  }

  it('lists the services returned by the API', () => {
    const el = render(() =>
      flushList([
        { id: '1', name: 'alpha', type: 'docker', version: 1, links: [], configuration: {} },
        { id: '2', name: 'beta', type: 'docker', version: 1, links: [], configuration: {} },
      ]),
    );
    expect(el.textContent).toContain('alpha');
    expect(el.textContent).toContain('beta');
  });

  it('shows an empty state when there are no services', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No services yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .match((req) => req.url.includes('/services'))
        .forEach((req) => req.flush('nope', { status: 500, statusText: 'Server Error' })),
    );
    expect(el.textContent).toContain('Could not load services');
  });

  it('deletes a service and refreshes the list', () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    const fixture = create(() =>
      flushList([
        { id: '1', name: 'alpha', type: 'docker', version: 1, links: [], configuration: {} },
        { id: '2', name: 'beta', type: 'docker', version: 1, links: [], configuration: {} },
      ]),
    );
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('button.btn-outline-danger') as HTMLButtonElement).click();

    httpTesting
      .expectOne((req) => req.method === 'DELETE' && req.url.includes('/services/1'))
      .flush(null, { status: 204, statusText: 'No Content' });

    flushList([
      { id: '2', name: 'beta', type: 'docker', version: 1, links: [], configuration: {} },
    ]);
    fixture.detectChanges();

    expect(el.textContent).not.toContain('alpha');
    expect(el.textContent).toContain('beta');
  });

  it('shows the unbound error at the top when a delete is rejected', () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    const fixture = create(() =>
      flushList([
        { id: '1', name: 'alpha', type: 'docker', version: 1, links: [], configuration: {} },
      ]),
    );
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('button.btn-outline-danger') as HTMLButtonElement).click();

    httpTesting
      .expectOne((req) => req.method === 'DELETE' && req.url.includes('/services/1'))
      .flush(
        {
          errors: [
            {
              code: 'SERVICE_LINKED',
              field: '',
              message: "service 'alpha' cannot be deleted because it is linked by: beta",
            },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect(el.querySelector('.alert-danger')?.textContent).toContain('linked by: beta');
  });
});
