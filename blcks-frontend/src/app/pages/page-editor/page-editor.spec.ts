import { Injectable } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Observable, of } from 'rxjs';

import { DropdownChoice } from '../../api';
import { EntitySource, provideEntitySource } from '../../dynamic-form/entity-source/entity-source';
import { PageEditor } from './page-editor';

@Injectable()
class StubDomains implements EntitySource {
  choices(): Observable<DropdownChoice[]> {
    return of([{ label: 'example.com', name: 'domain-1' }]);
  }
}

@Injectable()
class StubEnvironments implements EntitySource {
  choices(): Observable<DropdownChoice[]> {
    return of([{ label: 'default', name: 'environment-1' }]);
  }
}

const PAGES_CONFIG = {
  type: 'pages',
  create: { title: 'Pages', steps: [] },
  editor: {
    title: 'Pages',
    sections: [
      {
        id: 'general',
        type: 'vertical',
        options: [
          { type: 'text', attribute: 'name', readonly: true },
          {
            type: 'environmententitylist',
            attribute: 'domains',
            entity: 'domains',
            title: 'Domains',
          },
        ],
      },
    ],
  },
};

describe('PageEditor', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PageEditor],
      providers: [
        // a real /home route so the post-save navigation has a target
        provideRouter([{ path: 'home', children: [] }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideEntitySource('domains', StubDomains),
        provideEntitySource('environments', StubEnvironments),
        StubDomains,
        StubEnvironments,
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: '1' }), data: {} } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(
    service: { id: string; name: string; type: string },
    domains: {
      domain: { id: string; name: string };
      environment: { id: string; name: string };
    }[] = [],
  ): HTMLElement {
    const fixture = TestBed.createComponent(PageEditor);
    fixture.detectChanges();
    // the editor reads through the dedicated pages endpoint
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/pages/1'))
      .flush({ ...service, domains });
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([PAGES_CONFIG]);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('hosts the generic editor without tabs', () => {
    const el = render({ id: '1', name: 'my-site', type: 'pages' });
    expect(el.textContent).toContain('my-site');
    expect(el.textContent).toContain('Save');
    expect(el.querySelector('.tab-nav')).toBeNull();
  });

  it('shows not found for a service of a different type', () => {
    const el = render({ id: '1', name: 'other', type: 'validating' });
    expect(el.textContent).toContain('Service not found');
  });

  // the update posts the explicit domain and environment ids, not the whole form json - the
  // readonly name control round-trips its value into the form but must not reach the request
  it('saves the selected domain assignments through the pages endpoint', () => {
    const el = render({ id: '1', name: 'my-site', type: 'pages' }, [
      {
        domain: { id: 'domain-1', name: 'example.com' },
        environment: { id: 'environment-1', name: 'default' },
      },
    ]);

    const save = Array.from(el.querySelectorAll('button')).find((button) =>
      button.textContent?.includes('Save'),
    )!;
    save.click();

    httpTesting
      .expectOne((req) => {
        if (req.method !== 'PUT' || !req.url.endsWith('/pages/1')) {
          return false;
        }
        expect(req.body).toEqual({
          domains: [{ domain: 'domain-1', environment: 'environment-1' }],
        });
        return true;
      })
      .flush({ id: '1', name: 'my-site', type: 'pages', domains: [] });
  });
});
