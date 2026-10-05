import { TestBed } from '@angular/core/testing';
import { provideRouter, withRouterConfig } from '@angular/router';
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
        provideRouter(
          [{ path: 'environments', children: environmentsRoutes }],
          withRouterConfig({ paramsInheritanceStrategy: 'always' }),
        ),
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
          status: 'idle',
          statusTone: 'ok',
          health: 'healthy',
          created: '2026-08-09T10:00:00Z',
          ...overrides,
        }),
      );
  }

  function flushActiveDeployments(): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/active-deployments'))
      .forEach((req) => req.flush({ servers: [], withoutServer: [] }));
  }

  it('shows the name and the summary of the environment', async () => {
    const harness = await RouterTestingHarness.create('/environments/1');
    flushEnvironment();
    flushActiveDeployments();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('default');
    expect(el.querySelector('blcks-entity-overview-panel')).not.toBeNull();
  });

  it('opens on the active deployments tab', async () => {
    const harness = await RouterTestingHarness.create('/environments/1');
    flushEnvironment();
    flushActiveDeployments();
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent?.trim()).toBe(
      'Active deployments',
    );
    expect(el.querySelector('blcks-environment-active-deployments-tab')).not.toBeNull();
  });

  it('paints the provisioner status and the health', async () => {
    const harness = await RouterTestingHarness.create('/environments/1');
    flushEnvironment({ status: 'error', statusTone: 'error', health: 'unhealthy' });
    flushActiveDeployments();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const values = [...el.querySelectorAll('.card-body .font-mono')].map((node) => ({
      text: node.textContent?.trim(),
      className: node.className,
    }));

    expect(values.find((v) => v.text === 'error')?.className).toContain('status-text-failed');
    expect(values.find((v) => v.text === 'unhealthy')?.className).toContain('status-text-failed');
  });

  it('shows the created date and no updated date', async () => {
    const harness = await RouterTestingHarness.create('/environments/1');
    flushEnvironment();
    flushActiveDeployments();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Created');
    expect(el.textContent).not.toContain('Updated');
  });

  it('shows the error state when the environment cannot be loaded', async () => {
    const harness = await RouterTestingHarness.create('/environments/1');
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/environments/1'))
      .forEach((req) => req.flush('down', { status: 503, statusText: 'Service Unavailable' }));
    flushActiveDeployments();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')?.textContent).toContain(
      'Could not load the environment.',
    );
    const chrome = harness.fixture.nativeElement as HTMLElement;
    expect(chrome.querySelector('.page-subtitle')?.textContent).toContain(
      'An environment, with its own servers',
    );
    expect(
      Array.from(chrome.querySelectorAll('.tab-nav .nav-link')).map((tab) =>
        tab.textContent?.trim(),
      ),
    ).toEqual(['Active deployments', 'Maintenance window']);
  });
});
