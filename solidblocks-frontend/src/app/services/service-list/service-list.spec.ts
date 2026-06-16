import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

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

  function render(respond: () => void): HTMLElement {
    const fixture = TestBed.createComponent(ServiceList);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function flushList(services: ServiceResponse[]): void {
    httpTesting.match((req) => req.url.includes('/services')).forEach((req) => req.flush(services));
  }

  it('lists the services returned by the API', () => {
    const el = render(() =>
      flushList([
        { id: '1', name: 'alpha', type: 'docker', configuration: {} },
        { id: '2', name: 'beta', type: 'docker', configuration: {} },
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
});
