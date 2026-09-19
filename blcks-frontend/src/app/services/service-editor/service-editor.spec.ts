import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router, UrlTree } from '@angular/router';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { of, throwError } from 'rxjs';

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

/** The same configuration with a field a test can type into. */
const EDITABLE_CONFIG = {
  ...PAGES_CONFIG,
  editor: {
    title: 'Pages',
    sections: [
      {
        id: 'general',
        type: 'vertical',
        options: [{ type: 'text', attribute: 'name', readonly: false }],
      },
    ],
  },
};

/** The same configuration with a key-value editor, whose inputs are named by row. */
const KEY_VALUE_CONFIG = {
  ...PAGES_CONFIG,
  editor: {
    title: 'Pages',
    sections: [
      {
        id: 'environment',
        type: 'vertical',
        options: [{ type: 'keyvalue', attribute: 'environment', title: 'Environment variables' }],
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

  function create(service: { id: string; name: string; type: string }, config = PAGES_CONFIG) {
    const fixture = TestBed.createComponent(ServiceEditor);
    fixture.componentRef.setInput('load', () => of(service));
    fixture.componentRef.setInput('save', () => of(service));
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([config]);
    fixture.detectChanges();
    return fixture;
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

  /**
   * What the reader was working on is what they should be looking at afterwards; see FRONTEND.md,
   * "Editing returns to what was edited".
   */
  it('returns to the edited service after saving', async () => {
    configure({ serviceType: 'pages' });
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate');
    const fixture = create({ id: '1', name: 'my-site', type: 'pages' });

    const save = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.card-footer .btn-primary',
    )!;
    save.click();
    await fixture.whenStable();

    expect(navigate).toHaveBeenCalledWith(['/services', 'pages', '1']);
  });

  /** Save stays enabled; a form that does not pass says so on its fields (FRONTEND.md). */
  it('marks the fields and saves nothing when Save is selected on an invalid form', () => {
    configure({ serviceType: 'pages' });
    const service = { id: '1', name: 'my-site', type: 'pages' };
    const save = vi.fn(() => of(service));
    const fixture = TestBed.createComponent(ServiceEditor);
    fixture.componentRef.setInput('load', () => of(service));
    fixture.componentRef.setInput('save', save);
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([
        {
          ...PAGES_CONFIG,
          editor: {
            title: 'Pages',
            sections: [
              {
                id: 'general',
                type: 'vertical',
                options: [{ type: 'text', attribute: 'contact', title: 'Contact', required: true }],
              },
            ],
          },
        },
      ]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    const button = el.querySelector<HTMLButtonElement>('.card-footer .btn-primary')!;
    expect(button.disabled).toBe(false);
    expect(el.textContent).not.toContain('This field is required.');

    button.click();
    fixture.detectChanges();

    expect(save).not.toHaveBeenCalled();
    expect(el.textContent).toContain('This field is required.');
  });

  it('leaves the editor for the same service when the edit is cancelled', () => {
    configure({ serviceType: 'pages' });
    const fixture = create({ id: '1', name: 'my-site', type: 'pages' });

    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    // every exit of the editor, the header's and the footer's, goes to the one route
    const exits = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].filter(
      (button) => button.textContent?.includes('Cancel'),
    );
    expect(exits.length).toBeGreaterThan(0);
    exits.forEach((exit) => exit.click());

    expect(navigate).toHaveBeenCalledTimes(exits.length);
    navigate.mock.calls.forEach(([target]) =>
      expect(router.serializeUrl(target as UrlTree)).toBe('/services/pages/1'),
    );
  });

  it('shows no status summary card in edit mode', () => {
    configure({ serviceType: 'pages' });
    const el = render({ id: '1', name: 'my-site', type: 'pages' });

    expect(el.textContent).not.toContain('status:');
  });

  it('says the service could not be read rather than that it is not there', () => {
    configure({ serviceType: 'pages' });
    const fixture = TestBed.createComponent(ServiceEditor);
    fixture.componentRef.setInput('load', () => throwError(() => new Error('down')));
    fixture.componentRef.setInput('save', () => of({}));
    // a loader that fails ends the joined read at once, so the configurations are never asked for
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')?.textContent).toContain('Could not load the service');
    expect(el.textContent).not.toContain('Service not found');
  });

  it('shows not found when the service type does not match the route scope', () => {
    configure({ serviceType: 'pages' });
    const el = render({ id: '1', name: 'other', type: 'validating' });
    expect(el.textContent).toContain('Service not found');
  });

  // a key-value editor names its inputs by row, so an error the backend raises on the option
  // itself has no input to appear under: it goes to the alert rather than being lost
  it('shows an error on a key-value option in the alert', () => {
    configure({ serviceType: 'pages' });
    const config = {
      ...PAGES_CONFIG,
      editor: {
        title: 'Pages',
        sections: [
          {
            id: 'environment',
            type: 'vertical',
            options: [{ type: 'keyvalue', attribute: 'environment', readonly: false }],
          },
        ],
      },
    };
    const fixture = create({ id: '1', name: 'my-site', type: 'pages' }, config);
    fixture.componentRef.setInput('save', () =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: {
              errors: [{ code: 'PATTERN', field: 'environment', message: "'1BAD' is not a name" }],
            },
          }),
      ),
    );
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    el.querySelector<HTMLButtonElement>('.card-footer .btn-primary')!.click();
    fixture.detectChanges();

    expect(el.querySelector('.alert-danger')?.textContent).toContain("'1BAD' is not a name");
  });

  // the model is what a custom control reads. It is assembled when read rather than on every
  // keystroke, so what matters is that a reader never sees a stale one
  it('assembles the model from the form as it stands when it is read', () => {
    configure({ serviceType: 'pages' });
    const fixture = create({ id: '1', name: 'my-site', type: 'pages' }, EDITABLE_CONFIG);
    const editor = fixture.componentInstance;

    expect(editor.model()).toEqual({ name: 'my-site' });

    const input = (fixture.nativeElement as HTMLElement).querySelector('input')!;
    input.value = 'renamed';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(editor.model()).toEqual({ name: 'renamed' });
  });

  // nothing reads the model between the keystrokes, which is the case the lazy assembly is
  // for: what the reader finally sees still has to be the form as it stands
  it('answers the last change even when no one read the ones before it', () => {
    configure({ serviceType: 'pages' });
    const fixture = create({ id: '1', name: 'my-site', type: 'pages' }, EDITABLE_CONFIG);
    const input = (fixture.nativeElement as HTMLElement).querySelector('input')!;

    for (const value of ['r', 're', 'ren', 'rena']) {
      input.value = value;
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    }

    expect(fixture.componentInstance.model()).toEqual({ name: 'rena' });
  });
});
