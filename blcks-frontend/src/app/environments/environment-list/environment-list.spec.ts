import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';

import { EnvironmentList } from './environment-list';
import { EnvironmentResponse } from '../../api';

describe('EnvironmentList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EnvironmentList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function environment(overrides: Partial<EnvironmentResponse> = {}): EnvironmentResponse {
    return {
      id: 'env-1',
      resourceId: 'default',
      name: 'default',
      publicDefault: false,
      status: 'ok',
      statusTone: 'ok',
      health: 'healthy',
      created: '2026-06-21T10:00:00Z',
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

  // the row is the way into the environment's own page
  it('links each environment to its view', () => {
    const el = render(() => flushList([environment({ id: 'env-7', name: 'staging' })]));

    const link = el.querySelector('tbody tr td a') as HTMLAnchorElement | null;
    expect(link?.textContent?.trim()).toBe('staging');
    expect(link?.getAttribute('href')).toBe('/env-7');
  });

  it('marks the public default environment', () => {
    const el = render(() => flushList([environment({ publicDefault: true })]));
    expect(el.textContent).toContain('Yes');
  });

  // `ok` here means the diff found nothing to do, which the console paints quiet - green is
  // reserved for the health beside it, which is the one that says the environment answers.
  it('paints the status and the health of each environment', () => {
    const el = render(() =>
      flushList([environment({ status: 'error', statusTone: 'error', health: 'unhealthy' })]),
    );

    const cells = [...el.querySelectorAll('tbody tr td')].slice(3);
    expect(cells[0].textContent?.trim()).toBe('error');
    expect(cells[0].className).toContain('status-text-failed');
    expect(cells[1].textContent?.trim()).toBe('unhealthy');
    expect(cells[1].className).toContain('status-text-failed');
  });

  it('shows the empty state when there are no environments', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No environments yet');
  });

  it('offers the add action', () => {
    const el = render(() => flushList([environment()]));
    expect(el.querySelector('a.btn-primary')).not.toBeNull();
    expect(el.textContent).toContain('Add environment');
  });

  // the limit lives on the backend alone: the console cannot know it without mirroring a number
  // that drifts, so it offers the action and lets the refused create say the tenant is full
  it('keeps offering the add action however many environments the tenant holds', () => {
    const el = render(() =>
      flushList(
        Array.from({ length: 9 }, (_, index) =>
          environment({ id: `env-${index}`, name: `env-${index}` }),
        ),
      ),
    );
    expect(el.querySelector('a.btn-primary')).not.toBeNull();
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
