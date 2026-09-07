import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { JavaSpringEditor } from './java-spring-editor';

// the editor definition the backend serves for the type, reduced to the ports and the
// logging switch: the artifact control talks to the artifacts endpoint on its own and is
// covered beside it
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
      {
        id: 'network',
        type: 'vertical',
        title: 'Ports',
        options: [
          {
            type: 'list',
            attribute: 'ports',
            title: 'Ports',
            summary: '{port}/{protocol}',
            options: [
              { type: 'number', attribute: 'port', required: true, title: 'Port' },
              {
                type: 'choice',
                attribute: 'protocol',
                display: 'dropdown',
                required: true,
                title: 'Protocol',
                choices: [
                  { label: 'HTTP', name: 'http' },
                  { label: 'TCP', name: 'tcp' },
                ],
              },
              { type: 'boolean', attribute: 'public', title: 'Public' },
            ],
          },
        ],
      },
      {
        id: 'logging',
        type: 'vertical',
        title: 'Logging',
        options: [
          { type: 'boolean', attribute: 'structuredLogging', title: 'Enable structured logging' },
        ],
      },
    ],
  },
};

describe('JavaSpringEditor', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [JavaSpringEditor],
      providers: [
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

  function render(
    ports: { port: number; protocol: string; public?: boolean }[],
    structuredLogging = false,
  ) {
    const fixture = TestBed.createComponent(JavaSpringEditor);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/java-spring/1'))
      .flush({
        id: '1',
        name: 'checkout',
        type: 'java-spring',
        artifact: null,
        ports,
        structuredLogging,
      });
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([JAVA_SPRING_CONFIG]);
    fixture.detectChanges();
    return fixture;
  }

  it('shows the ports the service listens on', () => {
    const el = render([{ port: 8080, protocol: 'http' }]).nativeElement as HTMLElement;

    expect(el.textContent).toContain('8080/http');
  });

  it('saves the ports beside the artifact', () => {
    // the stored port is the public one; the port added below is not, so both halves of the
    // flag make the round trip
    const fixture = render([{ port: 8080, protocol: 'http', public: true }]);
    const el = fixture.nativeElement as HTMLElement;

    // add a second port through the list's dialog
    (el.querySelector('.btn-outline-primary') as HTMLButtonElement).click();
    fixture.detectChanges();
    const port = el.querySelector('.modal input') as HTMLInputElement;
    port.value = '9090';
    port.dispatchEvent(new Event('input'));
    const protocol = el.querySelector('.modal select') as HTMLSelectElement;
    protocol.value = 'tcp';
    protocol.dispatchEvent(new Event('change'));
    (el.querySelector('.modal-footer .btn-primary') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.textContent).toContain('9090/tcp');

    (el.querySelector('.card-footer .btn-primary') as HTMLButtonElement).click();

    const put = httpTesting.expectOne(
      (req) => req.method === 'PUT' && req.url.endsWith('/services/java-spring/1'),
    );
    expect(put.request.body).toEqual({
      artifact: undefined,
      ports: [
        { port: 8080, protocol: 'http', public: true },
        { port: 9090, protocol: 'tcp', public: false },
      ],
      structuredLogging: false,
      // nothing selected is posted as the empty string, not dropped: sent as undefined it would
      // leave the stored choice alone, and the exporter could never be turned off
      metrics: '',
      links: [],
    });
  });

  it('shows the stored logging switch and posts it back', () => {
    const fixture = render([{ port: 8080, protocol: 'http' }], true);
    const el = fixture.nativeElement as HTMLElement;

    const toggle = el.querySelector('.form-switch input') as HTMLInputElement;
    expect(toggle.checked).toBe(true);

    toggle.checked = false;
    toggle.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    (el.querySelector('.card-footer .btn-primary') as HTMLButtonElement).click();

    const put = httpTesting.expectOne(
      (req) => req.method === 'PUT' && req.url.endsWith('/services/java-spring/1'),
    );
    expect((put.request.body as { structuredLogging: boolean }).structuredLogging).toBe(false);
  });
});
