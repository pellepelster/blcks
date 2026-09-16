import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { of, throwError } from 'rxjs';

import { ServiceView } from './service-view';
import { pageOf } from '../../shared/testing/paged';

const PAGES_CONFIG = {
  type: 'pages',
  create: { title: 'Pages', steps: [] },
  editor: {
    title: 'Pages',
    sections: [
      {
        id: 'general',
        type: 'vertical',
        title: 'General',
        options: [
          { type: 'text', attribute: 'name', readonly: true },
          { type: 'entitylist', attribute: 'domains', entity: 'domains', title: 'Domains' },
        ],
      },
    ],
  },
};

const ARTIFACT_CONFIG = {
  type: 'pages',
  create: { title: 'Pages', steps: [] },
  editor: {
    title: 'Pages',
    sections: [
      {
        id: 'runtime',
        type: 'vertical',
        title: 'Runtime',
        options: [
          {
            type: 'artifact',
            attribute: 'artifact',
            artifactType: 'application-jar',
            title: 'Application archive',
          },
        ],
      },
    ],
  },
};

const GENERATION = {
  id: 'a-1',
  resourceId: 'art-1',
  service: '1',
  name: 'application-jar',
  generation: 3,
  filename: 'app-1.4.2.jar',
  contentType: 'application/java-archive',
  sizeBytes: 1024,
  sha256: 'ab12cd34',
  created: '2026-08-09T10:00:00Z',
  referenced: true,
};

const LINK_CONFIG = {
  type: 'pages',
  create: { title: 'Pages', steps: [] },
  editor: {
    title: 'Pages',
    sections: [
      {
        id: 'links',
        type: 'vertical',
        title: 'Links',
        options: [
          {
            type: 'servicelink',
            attribute: 'links',
            targetTypes: ['postgresql-standalone'],
            title: 'Links',
          },
        ],
      },
    ],
  },
};

describe('ServiceView', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServiceView],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: '1' }), data: {} } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(service: Record<string, unknown>): HTMLElement {
    const fixture = TestBed.createComponent(ServiceView);
    fixture.componentRef.setInput('expectedType', 'pages');
    // load is required: hosts supply their type's endpoint
    fixture.componentRef.setInput('load', () => of(service));
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([PAGES_CONFIG]);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders options as labels and values without input controls', () => {
    const el = render({ id: '1', name: 'my-site', type: 'pages', token: 'hunter2' });

    expect(el.textContent).toContain('General');
    expect(el.textContent).toContain('Name');
    expect(el.textContent).toContain('my-site');
    expect(el.querySelector('input')).toBeNull();
    expect(el.querySelector('select')).toBeNull();
  });

  it('renders an empty entity list selection as a dash', () => {
    const el = render({ id: '1', name: 'my-site', type: 'pages', token: 'hunter2', domains: [] });

    expect(el.textContent).toContain('Domains');
    expect(el.textContent).toContain('-');
  });

  // a 500 or a lost connection says nothing about whether the service exists; "not found"
  // would send the reader looking for a service that is very likely still there
  it('says the service could not be read rather than that it is not there', () => {
    const fixture = TestBed.createComponent(ServiceView);
    fixture.componentRef.setInput('expectedType', 'pages');
    fixture.componentRef.setInput('load', () => throwError(() => new Error('down')));
    // a loader that fails ends the joined read at once, so the configurations are never asked for
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')?.textContent).toContain('Could not load the service');
    expect(el.textContent).not.toContain('Service not found');
  });

  it('shows not found for a service of a different type', () => {
    const el = render({ id: '1', name: 'other', type: 'validating' });

    expect(el.textContent).toContain('Service not found');
  });

  it('reloads when the loader is replaced', () => {
    const fixture = TestBed.createComponent(ServiceView);
    fixture.componentRef.setInput('expectedType', 'pages');
    fixture.componentRef.setInput('load', () => of({ id: '1', name: 'before', type: 'pages' }));
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([PAGES_CONFIG]);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('before');

    // what a version switch does: same route, a loader scoped to another version
    fixture.componentRef.setInput('load', () => of({ id: '1', name: 'after', type: 'pages' }));
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([PAGES_CONFIG]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('after');
    expect(el.textContent).not.toContain('before');
  });

  function renderArtifact(service: Record<string, unknown>, generations: unknown[]): HTMLElement {
    const fixture = TestBed.createComponent(ServiceView);
    fixture.componentRef.setInput('expectedType', 'pages');
    fixture.componentRef.setInput('load', () => of(service));
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([ARTIFACT_CONFIG]);
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/1/artifacts/application-jar'),
      )
      .flush(pageOf(generations));
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders the selected artifact as its filename and checksum', () => {
    const el = renderArtifact({ id: '1', name: 'my-site', type: 'pages', artifact: 'a-1' }, [
      GENERATION,
    ]);

    expect(el.textContent).toContain('Application archive');
    expect(el.textContent).toContain('app-1.4.2.jar');
    expect(el.textContent).toContain('SHA-256');
    expect(el.textContent).toContain('ab12cd34');
    // the generation counts uploads, not configuration versions - it is not shown
    expect(el.textContent).not.toContain('Version 3');
    // still a read-only rendering, artifact or not
    expect(el.querySelector('input')).toBeNull();
  });

  it('renders a dash when the stored artifact matches no generation', () => {
    const el = renderArtifact({ id: '1', name: 'my-site', type: 'pages', artifact: 'gone' }, []);

    expect(el.textContent).toContain('Application archive');
    expect(el.textContent).not.toContain('app-1.4.2.jar');
    expect(el.textContent).toContain('SHA-256');
    expect(el.querySelectorAll('.view-entry dd')).toHaveLength(2);
    [...el.querySelectorAll('.view-entry dd')].forEach((dd) =>
      expect(dd.textContent?.trim()).toBe('-'),
    );
  });

  it('says the generations could not be read rather than showing the artifact as empty', () => {
    const fixture = TestBed.createComponent(ServiceView);
    fixture.componentRef.setInput('expectedType', 'pages');
    fixture.componentRef.setInput('load', () =>
      of({ id: '1', name: 'my-site', type: 'pages', artifact: 'a-1' }),
    );
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([ARTIFACT_CONFIG]);
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/1/artifacts/application-jar'),
      )
      .error(new ProgressEvent('error'));
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    // the configuration was read, so the sections stay and the alert stands over them
    expect(el.textContent).toContain('Application archive');
    expect(el.querySelector('.alert-danger')?.textContent).toContain(
      'Could not load the uploaded files',
    );
  });

  it('says the linked services could not be read rather than naming them unknown alone', () => {
    const fixture = TestBed.createComponent(ServiceView);
    fixture.componentRef.setInput('expectedType', 'pages');
    fixture.componentRef.setInput('load', () =>
      of({
        id: '1',
        name: 'shop',
        type: 'pages',
        links: [{ service: 'db-1', groups: ['connection'] }],
      }),
    );
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([LINK_CONFIG]);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .error(new ProgressEvent('error'));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/db-1/link-variables'))
      .error(new ProgressEvent('error'));
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')?.textContent).toContain(
      'Could not load the linked services',
    );
  });

  it('renders a link by the target name with the variables of its ticked groups', () => {
    const fixture = TestBed.createComponent(ServiceView);
    fixture.componentRef.setInput('expectedType', 'pages');
    fixture.componentRef.setInput('load', () =>
      of({
        id: '1',
        name: 'shop',
        type: 'pages',
        links: [{ service: 'db-1', groups: ['connection'] }],
      }),
    );
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([LINK_CONFIG]);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush(pageOf([{ id: 'db-1', name: 'database-1', type: 'postgresql-standalone' }]));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/db-1/link-variables'))
      .flush([
        {
          id: 'connection',
          title: 'Connection',
          variables: [
            { name: 'BLCKS_DATABASE_1_HOST', description: 'The address.', secret: false },
          ],
        },
        {
          id: 'admin',
          title: 'Superuser',
          variables: [
            { name: 'BLCKS_DATABASE_1_ADMIN_USER', description: 'The name.', secret: false },
          ],
        },
      ]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Links: database-1');
    expect(el.textContent).toContain('BLCKS_DATABASE_1_HOST');
    expect(el.textContent).not.toContain('BLCKS_DATABASE_1_ADMIN_USER');
  });
});
