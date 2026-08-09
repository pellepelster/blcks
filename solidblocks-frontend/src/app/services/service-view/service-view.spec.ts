import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { of } from 'rxjs';

import { ServiceView } from './service-view';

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
          { type: 'secret', attribute: 'token' },
          { type: 'entitylist', attribute: 'domains', entity: 'domains', title: 'Domains' },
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

  it('masks secret values', () => {
    const el = render({ id: '1', name: 'my-site', type: 'pages', token: 'hunter2' });

    expect(el.textContent).not.toContain('hunter2');
    expect(el.textContent).toContain('••••••••');
  });

  it('shows not found for a service of a different type', () => {
    const el = render({ id: '1', name: 'other', type: 'validating' });

    expect(el.textContent).toContain('Service not found');
  });
});
