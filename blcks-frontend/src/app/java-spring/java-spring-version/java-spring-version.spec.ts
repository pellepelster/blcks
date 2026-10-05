import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { javaSpringRoutes } from '../java-spring.routes';
import { pageOf } from '../../shared/testing/paged';

const JAVA_SPRING_CONFIG = {
  type: 'java-spring',
  create: { title: 'Java Spring', steps: [] },
  editor: {
    title: 'Java Spring',
    sections: [
      {
        id: 'general',
        type: 'vertical',
        options: [
          { type: 'text', attribute: 'name', readonly: true },
          { type: 'number', attribute: 'port', title: 'Port' },
        ],
      },
    ],
  },
};

const VERSIONS = [
  { version: 0, timestamp: '2026-08-09T10:00:00Z' },
  { version: 1, timestamp: '2026-08-09T11:00:00Z' },
  { version: 2, timestamp: '2026-08-09T12:00:00Z' },
];

describe('JavaSpringVersion', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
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

  function flushCommon(harness: RouterTestingHarness, port: number, versions = VERSIONS): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/java-spring/1'))
      .flush({ id: '1', name: 'my-api', type: 'java-spring', port });
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/versions'))
      .flush(pageOf(versions));
    harness.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([JAVA_SPRING_CONFIG]);
  }

  function actionHrefs(el: HTMLElement): (string | null)[] {
    return [...el.querySelectorAll('.page-actions a')].map((a) => a.getAttribute('href'));
  }

  it('renders the stored configuration without the tab bar', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1/versions/1');

    flushCommon(harness, 9090);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('my-api');
    expect(el.textContent).toContain('9090');
    expect(el.querySelector('.tab-nav')).toBeNull();
  });

  it('summarises the version and when it was saved in the top panel', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1/versions/1');

    flushCommon(harness, 9090);
    harness.detectChanges();

    const panel = (harness.fixture.nativeElement as HTMLElement).querySelector(
      'blcks-entity-overview-panel',
    );
    expect(panel?.textContent).toContain('my-api');
    expect(panel?.textContent).toContain('Version');
    expect(panel?.querySelectorAll('.font-mono')[1].textContent).toContain('1');
    expect(panel?.textContent).toContain('Created');
    expect(panel?.textContent).not.toContain('Updated');
  });

  it('asks for the version in the route', async () => {
    await RouterTestingHarness.create('/services/java-spring/1/versions/1');

    const scoped = httpTesting.match(
      (req) => req.method === 'GET' && req.url.endsWith('/java-spring/1'),
    );
    expect(scoped.map((req) => req.request.params.get('version'))).toContain('1');
  });

  it('walks back to the older version and forward to the service itself', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1/versions/1');

    flushCommon(harness, 9090);
    harness.detectChanges();

    expect(actionHrefs(harness.fixture.nativeElement as HTMLElement)).toEqual([
      '/services/java-spring/1/versions/0',
      '/services/java-spring/1',
      '/services/java-spring/1',
    ]);
  });

  it('keeps the navigation and the current-version action in one button group', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1/versions/1');

    flushCommon(harness, 9090);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const groups = el.querySelectorAll('.page-actions .btn-group');
    expect(groups).toHaveLength(1);
    expect(groups[0].querySelectorAll('.btn')).toHaveLength(3);
  });

  it('offers no way further back at the oldest version', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1/versions/0');

    flushCommon(harness, 8080);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(actionHrefs(el)).toEqual([
      '/services/java-spring/1/versions/1',
      '/services/java-spring/1',
    ]);
    expect(el.querySelector('.page-actions .disabled')?.textContent).toContain('←');
  });

  it('redirects to the service when the newest version is asked for', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1/versions/2');

    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/java-spring/1'))
      .forEach((req) => req.flush({ id: '1', name: 'my-api', type: 'java-spring', port: 9090 }));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/versions'))
      .flush(pageOf(VERSIONS));
    await harness.fixture.whenStable();
    harness.detectChanges();

    expect(TestBed.inject(Router).url).toBe('/services/java-spring/1/configuration');
  });

  it('says the history could not be read rather than that the version is gone', async () => {
    const harness = await RouterTestingHarness.create('/services/java-spring/1/versions/1');

    httpTesting
      .match((req) => req.method === 'GET' && req.url.includes('/java-spring/1'))
      .forEach((req) => req.flush('down', { status: 503, statusText: 'Service Unavailable' }));
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/services/1/versions'))
      .forEach((req) => req.flush('down', { status: 503, statusText: 'Service Unavailable' }));
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')?.textContent).toContain(
      'Could not load the version history.',
    );
    expect(el.textContent).not.toContain('This version does not exist.');
  });
});
