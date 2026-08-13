import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { PageEditor } from './page-editor';

const PAGES_CONFIG = {
  type: 'pages',
  create: { title: 'Pages', steps: [] },
  editor: {
    title: 'Pages',
    sections: [
      {
        id: 'general',
        type: 'vertical',
        options: [{ type: 'text', attribute: 'name', readonly: true }],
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
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: '1' }), data: {} } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(service: { id: string; name: string; type: string }): HTMLElement {
    const fixture = TestBed.createComponent(PageEditor);
    fixture.detectChanges();
    // the editor reads through the dedicated pages endpoint
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/pages/1'))
      .flush({ ...service, domains: [] });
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

  it('saves through the pages endpoint', () => {
    const el = render({ id: '1', name: 'my-site', type: 'pages' });

    const save = Array.from(el.querySelectorAll('button')).find((button) =>
      button.textContent?.includes('Save'),
    )!;
    save.click();

    httpTesting
      .expectOne((req) => req.method === 'PUT' && req.url.endsWith('/pages/1'))
      .flush({ id: '1', name: 'my-site', type: 'pages', domains: [] });
  });
});
