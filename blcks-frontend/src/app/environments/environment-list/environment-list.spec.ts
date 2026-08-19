import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { EnvironmentList } from './environment-list';
import { EnvironmentResponse } from '../../api';

describe('EnvironmentList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EnvironmentList],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function environment(overrides: Partial<EnvironmentResponse> = {}): EnvironmentResponse {
    return {
      id: 'env-1',
      resourceId: 'default',
      name: 'default',
      publicDefault: false,
      ...overrides,
    };
  }

  function render(respond: () => void): HTMLElement {
    const fixture: ComponentFixture<EnvironmentList> = TestBed.createComponent(EnvironmentList);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function flushList(environments: EnvironmentResponse[]): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/environments'))
      .forEach((req) => req.flush(environments));
  }

  it('lists environments with their name and resource id', () => {
    const el = render(() => flushList([environment({ name: 'staging', resourceId: 'stg1' })]));
    expect(el.textContent).toContain('staging');
    expect(el.textContent).toContain('stg1');
  });

  it('marks the public default environment', () => {
    const el = render(() => flushList([environment({ publicDefault: true })]));
    expect(el.textContent).toContain('Yes');
  });

  it('shows the empty state when there are no environments', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No environments yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .match((req) => req.url.endsWith('/environments'))
        .forEach((req) => req.flush('nope', { status: 500, statusText: 'Server Error' })),
    );
    expect(el.textContent).toContain('Could not load environments');
  });
});
