import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { ServiceWizard } from './service-wizard';

const PAGES_CONFIG = {
  type: 'pages',
  create: {
    title: 'Create page',
    steps: [
      {
        id: 'general',
        children: [
          { id: 'main', type: 'vertical', options: [{ type: 'text', attribute: 'name' }] },
        ],
      },
    ],
  },
};

describe('ServiceWizard', () => {
  let httpTesting: HttpTestingController;

  function configure(queryParams: Record<string, string>): void {
    TestBed.configureTestingModule({
      imports: [ServiceWizard],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap(queryParams) } },
        },
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  }

  function render(): HTMLElement {
    const fixture = TestBed.createComponent(ServiceWizard);
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([PAGES_CONFIG]);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('starts with the type chooser when no type is requested', () => {
    configure({});
    const el = render();

    expect(el.textContent).toContain('Choose a service type');
    expect(el.querySelector('.type-card')?.textContent).toContain('pages');
  });

  it('skips the type chooser when the requested type exists', () => {
    configure({ type: 'pages' });
    const el = render();

    expect(el.textContent).not.toContain('Choose a service type');
    expect(el.textContent).toContain('Create page');
  });

  it('falls back to the type chooser for an unknown requested type', () => {
    configure({ type: 'surprise' });
    const el = render();

    expect(el.textContent).toContain('Choose a service type');
  });
});
