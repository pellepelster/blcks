import { TestBed } from '@angular/core/testing';
import { provideRouter, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { javaSpringRoutes } from './java-spring.routes';
import { pageOf } from '../shared/testing/paged';

const JAVA_SPRING_CONFIG = {
  type: 'java-spring',
  create: { title: 'Java Spring', steps: [] },
  editor: {
    title: 'Java Spring',
    sections: [
      {
        id: 'general',
        type: 'vertical',
        options: [{ type: 'text', attribute: 'name', readonly: true }],
      },
    ],
  },
};

describe('java-spring service view', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
        // mirrors the app's router setup: tab children inherit :id from the parent
        provideRouter(
          [{ path: 'services/java-spring', children: javaSpringRoutes }],
          withRouterConfig({ paramsInheritanceStrategy: 'always' }),
        ),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  const SERVICE = {
    id: '1',
    name: 'my-api',
    type: 'java-spring',
    // runs on a machine of its own, and exports nothing
    capabilities: {
      requiresServer: true,
      supportsTakeout: false,
      supportsHealthCheck: true,
      supportsSecretRotation: false,
    },
    environmentStatus: [],
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    updated: '2026-08-09T11:00:00Z',
  };

  const ONE_VERSION = [{ version: 0, timestamp: '2026-08-09T10:00:00Z' }];

  function flushCommon(harness: RouterTestingHarness, versions = ONE_VERSION): void {
    // the shell reads the service once; the configuration tab renders that answer
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/java-spring/1'))
      .flush(SERVICE);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/status'))
      .flush({
        environments: [
          {
            deployment: 'dep-1',
            environment: { id: 'environment-1', resourceId: 'env0000000001', name: 'default' },
            version: 1,
            status: 'idle',
            statusTone: 'ok',
            health: 'healthy',
            healthTimestamp: '2026-08-09T11:00:00Z',
            statusTimestamp: '2026-08-09T11:00:00Z',
          },
        ],
      });
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/versions'))
      .flush(pageOf(versions));
    // only then does the configuration tab ask for the editor definition it renders through
    harness.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([JAVA_SPRING_CONFIG]);
  }

  it('shows title, summary and its tabs', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1');

    flushCommon(harness);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    // the heading says what kind of thing this is and what it is called, like every entity view
    expect(el.querySelector('h1')?.textContent?.trim()).toBe('Java Spring service my-api');
    expect(el.querySelector('.page-subtitle')?.textContent).toContain('A service describes');
    // the version is a detail, so the panel names it
    const panel = el.querySelector('blcks-entity-overview-panel')?.textContent ?? '';
    expect(panel).toContain('Version');
    expect(el.textContent).toContain('Created');
    expect(el.textContent).toContain('Updated');
    // the health alone is green; a status with nothing to do is quiet
    expect(el.querySelectorAll('.status-text-running')).toHaveLength(1);
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('idle');
    // what the service is set to run, and what it says while it runs
    const tabs = Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) =>
      tab.textContent?.trim(),
    );
    expect(tabs).toEqual([
      'Configuration',
      'Endpoints',
      'Connect',
      'Logs',
      'Metrics',
      'Activity log',
    ]);
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Configuration');
  });

  it('renders the edit action in the header button bar, not in the tab navigation', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1');

    flushCommon(harness);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.page-actions a')?.getAttribute('href')).toBe(
      '/services/java-spring/1/edit',
    );
    // the tab navigation carries tabs only
    expect(el.querySelectorAll('.tab-nav .btn')).toHaveLength(0);
  });

  // deploying is an action on the service, so it sits beside the editor rather than in a tab
  it('offers the deploy action beside the edit button', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1');

    flushCommon(harness);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const buttons = [...el.querySelectorAll('.page-actions button')].map((b) =>
      b.textContent?.trim(),
    );
    expect(buttons).toEqual(['Deploy...', 'Delete...']);
  });

  it('offers no history button while there is only the version a service is born with', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1');

    flushCommon(harness);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const hrefs = [...el.querySelectorAll('.page-actions a')].map((a) => a.getAttribute('href'));
    expect(hrefs).toEqual(['/services/java-spring/1/edit']);
  });

  // one bar in the upper right holds every action: history, edit and deploy, in that order
  it('holds every action in the one header group', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1');

    flushCommon(harness, [
      { version: 0, timestamp: '2026-08-09T10:00:00Z' },
      { version: 1, timestamp: '2026-08-09T11:00:00Z' },
    ]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const groups = el.querySelectorAll('.page-actions > .btn-group');
    expect(groups).toHaveLength(1);
    const labels = [...groups[0].querySelectorAll('.btn')].map((b) => b.textContent?.trim());
    expect(labels).toEqual(['←', 'Edit', 'Deploy...', 'Delete...']);
    // nothing sits beside the group
    expect(el.querySelectorAll('.page-actions .btn')).toHaveLength(labels.length);
  });

  it('links the history button at the newest version it does not already show', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1');

    flushCommon(harness, [
      { version: 0, timestamp: '2026-08-09T10:00:00Z' },
      { version: 1, timestamp: '2026-08-09T11:00:00Z' },
      { version: 2, timestamp: '2026-08-09T12:00:00Z' },
    ]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const hrefs = [...el.querySelectorAll('.page-actions a')].map((a) => a.getAttribute('href'));
    expect(hrefs).toEqual(['/services/java-spring/1/versions/1', '/services/java-spring/1/edit']);
  });
});
