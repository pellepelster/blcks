import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { of } from 'rxjs';

import { ServiceEditor } from './service-editor';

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

describe('ServiceEditor', () => {
  let httpTesting: HttpTestingController;

  function configure(routeData: Record<string, unknown>): void {
    TestBed.configureTestingModule({
      imports: [ServiceEditor],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: '1' }), data: routeData } },
        },
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  }

  function render(service: { id: string; name: string; type: string }): HTMLElement {
    const fixture = TestBed.createComponent(ServiceEditor);
    // load/save are required: hosts supply their type's endpoints
    fixture.componentRef.setInput('load', () => of(service));
    fixture.componentRef.setInput('save', () => of(service));
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([PAGES_CONFIG]);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('edits a service whose type matches the route scope', () => {
    configure({ serviceType: 'pages' });
    const el = render({ id: '1', name: 'my-site', type: 'pages' });
    expect(el.textContent).toContain('my-site');
    expect(el.textContent).not.toContain('Service not found');
  });

  it('shows no status summary card in edit mode', () => {
    configure({ serviceType: 'pages' });
    const el = render({ id: '1', name: 'my-site', type: 'pages' });

    expect(el.textContent).not.toContain('status:');
  });

  it('shows not found when the service type does not match the route scope', () => {
    configure({ serviceType: 'pages' });
    const el = render({ id: '1', name: 'other', type: 'validating' });
    expect(el.textContent).toContain('Service not found');
  });
});
