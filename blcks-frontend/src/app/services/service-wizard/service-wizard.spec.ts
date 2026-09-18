import { Injectable } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Observable, of, throwError } from 'rxjs';

import { Translations } from '../../i18n';
import { ServiceCreator, provideServiceCreator } from '../service-creator';
import { ServiceWizard } from './service-wizard';

/** Stands in for PagesCreator: records what the wizard hands its type's creator. */
@Injectable()
class StubPagesCreator implements ServiceCreator {
  static created: { name: string; configuration: Record<string, unknown> }[] = [];
  /** The refusal the next create answers with, in place of a created service. */
  static failure: HttpErrorResponse | null = null;

  create(name: string, configuration: Record<string, unknown>): Observable<{ id: string }> {
    StubPagesCreator.created.push({ name, configuration });
    return StubPagesCreator.failure
      ? throwError(() => StubPagesCreator.failure)
      : of({ id: 'svc-new' });
  }
}

const UNCREATABLE_CONFIG = {
  type: 'surprise',
  create: { title: 'Create surprise', steps: [] },
};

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
    StubPagesCreator.created = [];
    StubPagesCreator.failure = null;
    TestBed.configureTestingModule({
      imports: [ServiceWizard],
      providers: [
        // a real /home route so the post-create navigation has a target
        provideRouter([{ path: 'home', children: [] }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideServiceCreator('pages', StubPagesCreator),
        StubPagesCreator,
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap(queryParams) } },
        },
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  }

  let fixture: ComponentFixture<ServiceWizard>;

  function render(configs: unknown[] = [PAGES_CONFIG]): HTMLElement {
    fixture = TestBed.createComponent(ServiceWizard);
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush(configs);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('starts with the type chooser when no type is requested', () => {
    configure({});
    const el = render();

    expect(el.textContent).toContain('Select the service type you want to create');
    // the card names the type the way a reader knows it, not by the id that addresses the route
    expect(el.querySelector('.type-card')?.textContent).toContain('Pages');
  });

  it('skips the type chooser when the requested type exists', () => {
    configure({ type: 'pages' });
    const el = render();

    expect(el.textContent).not.toContain('Select the service type you want to create');
    expect(el.textContent).toContain('Create page');
  });

  it('falls back to the type chooser for an unknown requested type', () => {
    configure({ type: 'surprise' });
    const el = render();

    expect(el.textContent).toContain('Select the service type you want to create');
  });

  // cancelling undoes the type pick, not the decision to create a service: the reader lands on
  // the chooser rather than off the page
  it('returns to the type chooser when the wizard is cancelled', () => {
    configure({ type: 'pages' });
    const el = render();
    expect(el.textContent).toContain('Create page');

    Array.from(el.querySelectorAll('button'))
      .find((button) => button.textContent?.includes('Cancel'))
      ?.click();
    fixture.detectChanges();

    expect(el.textContent).toContain('Select the service type you want to create');
    expect(el.querySelector('.type-card')?.textContent).toContain('Pages');
  });

  // the configuration arrives in English and is rendered from the catalog of the active locale,
  // keyed by type, step id and attribute (see localizeConfiguration)
  it('renders the configuration in the active locale', async () => {
    configure({});
    await TestBed.inject(Translations).setLocale('de');
    const el = render();

    expect(el.querySelector('.type-description')?.textContent).toBe(
      'Statische Websites, bereitgestellt auf Ihren eigenen Domains',
    );
    el.querySelector<HTMLButtonElement>('.type-card')?.click();
    fixture.detectChanges();
    expect(el.querySelector('blcks-wizard-step h3')?.textContent).toBe('Allgemein');
  });

  // each type is created through its own endpoint, so a type without a registered
  // creator has nothing to submit to and is not offered
  it('offers only types a creator is registered for', () => {
    configure({});
    const el = render([PAGES_CONFIG, UNCREATABLE_CONFIG]);

    const types = Array.from(el.querySelectorAll('.type-card')).map((card) => card.textContent);
    expect(types.join()).toContain('Pages');
    expect(types.join()).not.toContain('surprise');
  });

  // the final step has no Continue, so it is the submit that has to say what is missing
  it('marks the fields on Create rather than greying the button', () => {
    configure({ type: 'pages' });
    const el = render([
      {
        ...PAGES_CONFIG,
        create: {
          title: 'Create page',
          steps: [
            {
              id: 'general',
              children: [
                {
                  id: 'main',
                  type: 'vertical',
                  options: [{ type: 'text', attribute: 'name', required: true }],
                },
              ],
            },
          ],
        },
      },
    ]);
    const submit = Array.from(el.querySelectorAll('button')).find((button) =>
      button.textContent?.includes('Create service'),
    )!;

    expect(submit.disabled).toBe(false);
    submit.click();
    fixture.detectChanges();

    expect(el.querySelector('.invalid-feedback')?.textContent).toContain('This field is required');
    expect(StubPagesCreator.created).toEqual([]);
  });

  // a create refused on the name after the wizard moved past the general step: no visible
  // control carries that field, so the alert says it rather than nothing happening
  it('shows a refusal naming a field of an earlier step in the alert', () => {
    configure({ type: 'pages' });
    StubPagesCreator.failure = new HttpErrorResponse({
      status: 400,
      error: {
        errors: [
          { code: 'NAME_TAKEN', field: 'name', message: 'a service with this name already exists' },
        ],
      },
    });
    const el = render([
      {
        ...PAGES_CONFIG,
        create: {
          ...PAGES_CONFIG.create,
          steps: [
            ...PAGES_CONFIG.create.steps,
            {
              id: 'extra',
              children: [
                { id: 'extra', type: 'vertical', options: [{ type: 'text', attribute: 'note' }] },
              ],
            },
          ],
        },
      },
    ]);
    const button = (text: string) =>
      Array.from(el.querySelectorAll('button')).find((candidate) =>
        candidate.textContent?.includes(text),
      )!;

    (el.querySelector('input') as HTMLInputElement).value = 'taken';
    (el.querySelector('input') as HTMLInputElement).dispatchEvent(new Event('input'));
    button('Continue').click();
    httpTesting.expectOne((req) => req.url.endsWith('/services/wizard/validate-step')).flush({});
    fixture.detectChanges();
    button('Create service').click();
    fixture.detectChanges();

    expect(el.querySelector('.alert')?.textContent).toContain(
      'a service with this name already exists',
    );
  });

  it("creates through the selected type's creator", () => {
    configure({ type: 'pages' });
    const el = render();

    (el.querySelector('input') as HTMLInputElement).value = 'my-site';
    (el.querySelector('input') as HTMLInputElement).dispatchEvent(new Event('input'));
    const submit = Array.from(el.querySelectorAll('button')).find((button) =>
      button.textContent?.includes('Create service'),
    )!;
    submit.click();

    expect(StubPagesCreator.created).toEqual([{ name: 'my-site', configuration: {} }]);
    httpTesting.verify();
  });
});
