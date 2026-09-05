import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { environmentsRoutes } from '../environments.routes';
import { EnvironmentResponse } from '../../api';

describe('EnvironmentView', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'environments', children: environmentsRoutes }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function flushEnvironment(overrides: Partial<EnvironmentResponse> = {}): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/environments/1'))
      .forEach((req) =>
        req.flush({
          id: '1',
          resourceId: 'default',
          name: 'default',
          publicDefault: true,
          status: 'ok',
          statusTone: 'ok',
          health: 'healthy',
          created: '2026-08-09T10:00:00Z',
          ...overrides,
        }),
      );
  }

  it('shows the name and the summary of the environment', async () => {
    const harness = await RouterTestingHarness.create('/environments/1');
    flushEnvironment();
    harness.detectChanges();

    const el = harness.routeNativeElement as HTMLElement;
    expect(el.textContent).toContain('default');
    expect(el.querySelector('blcks-entity-overview-panel')).not.toBeNull();
  });

  // `ok` is the diff finding nothing to do, which the console paints quiet; the health beside it
  // is the one that says the environment answers
  it('paints the provisioner status and the health', async () => {
    const harness = await RouterTestingHarness.create('/environments/1');
    flushEnvironment({ status: 'error', statusTone: 'error', health: 'unhealthy' });
    harness.detectChanges();

    const el = harness.routeNativeElement as HTMLElement;
    const values = [...el.querySelectorAll('.card-body .font-mono')].map((node) => ({
      text: node.textContent?.trim(),
      className: node.className,
    }));

    expect(values.find((v) => v.text === 'error')?.className).toContain('status-text-failed');
    expect(values.find((v) => v.text === 'unhealthy')?.className).toContain('status-text-failed');
  });

  // an environment carries no updated date, so the panel is told to leave that cell out rather
  // than render it empty
  it('shows the created date and no updated date', async () => {
    const harness = await RouterTestingHarness.create('/environments/1');
    flushEnvironment();
    harness.detectChanges();

    const el = harness.routeNativeElement as HTMLElement;
    expect(el.textContent).toContain('Created');
    expect(el.textContent).not.toContain('Updated');
  });

  it('shows the error state when the environment cannot be loaded', async () => {
    const harness = await RouterTestingHarness.create('/environments/1');
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/environments/1'))
      .forEach((req) => req.flush('down', { status: 503, statusText: 'Service Unavailable' }));
    harness.detectChanges();

    const el = harness.routeNativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')?.textContent).toContain(
      'Could not load the environment.',
    );
  });
});
