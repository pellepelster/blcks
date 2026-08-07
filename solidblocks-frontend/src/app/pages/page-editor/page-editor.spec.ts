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

  function render(service: { id: string; name: string; type: string }): HTMLElement {
    const fixture = TestBed.createComponent(PageEditor);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1'))
      .flush(service);
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([PAGES_CONFIG]);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('hosts the generic editor and the pages-specific deployment hint', () => {
    const el = render({ id: '1', name: 'my-site', type: 'pages' });
    expect(el.textContent).toContain('my-site');
    expect(el.textContent).toContain('Publish');
    expect(el.textContent).toContain('s3://my-site');
  });

  it('shows not found for a service of a different type', () => {
    const el = render({ id: '1', name: 'other', type: 'validating' });
    expect(el.textContent).toContain('Service not found');
    expect(el.textContent).not.toContain('Publish');
  });
});
