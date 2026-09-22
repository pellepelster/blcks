import { Component, Signal, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import {
  ServiceLinkConfigurationOption,
  ServiceLinkGroupResponse,
  ServiceResponse,
} from '../../api';
import { ServiceLinkSelect } from './service-link-select';
import { DynamicFormModel } from '../dynamic-form-model';
import { pageOf } from '../../shared/testing/paged';

const OPTION: ServiceLinkConfigurationOption = {
  type: 'servicelink',
  attribute: 'links',
  targetTypes: ['postgresql-standalone'],
  title: 'Links',
  required: false,
  readonly: false,
};

function service(overrides: Partial<ServiceResponse>): ServiceResponse {
  return {
    id: 'svc-x',
    name: 'service',
    type: 'postgresql-standalone',
    status: 'idle',
    statusTone: 'ok',
    health: 'ok',
    created: '2026-08-20T10:00:00Z',
    ...overrides,
  } as ServiceResponse;
}

const SERVICES: ServiceResponse[] = [
  service({ id: 'svc-1', name: 'app', type: 'java-spring' }),
  service({ id: 'db-1', name: 'database-1' }),
  service({ id: 'db-2', name: 'database-2' }),
  service({ id: 'pages-1', name: 'site', type: 'pages' }),
];

const GROUPS: ServiceLinkGroupResponse[] = [
  {
    id: 'connection',
    title: 'Connection',
    description: 'Where the instance listens.',
    variables: [
      { name: 'BLCKS_DATABASE_1_HOST', description: 'The address.', secret: false },
      { name: 'BLCKS_DATABASE_1_PORT', description: 'The port.', secret: false },
    ],
  },
  {
    id: 'admin',
    title: 'Superuser',
    description: 'The account blcks makes databases with.',
    variables: [
      { name: 'BLCKS_DATABASE_1_ADMIN_USER', description: 'The name.', secret: false },
      { name: 'BLCKS_DATABASE_1_ADMIN_PASSWORD', description: 'The password.', secret: true },
    ],
  },
];

@Component({
  selector: 'blcks-test-host',
  imports: [ServiceLinkSelect],
  template: `<blcks-service-link-select [option]="option" [control]="control" field="links" />`,
  providers: [{ provide: DynamicFormModel, useExisting: TestHost }],
})
class TestHost implements DynamicFormModel {
  readonly option = OPTION;
  readonly control = new FormControl<unknown>([]);
  readonly model: Signal<Record<string, unknown>> = signal({});
  readonly serviceType = signal('java-spring');
  readonly serviceId = signal<string | undefined>('svc-1');
}

describe('ServiceLinkSelect', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TestHost],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(links: { service: string; groups: string[] }[] = []) {
    const fixture = TestBed.createComponent(TestHost);
    fixture.componentInstance.control.setValue(links);
    fixture.detectChanges();
    httpTesting
      .match((req) => req.url.endsWith('/services'))
      .forEach((req) => req.flush(pageOf(SERVICES)));
    fixture.detectChanges();
    return fixture;
  }

  function flushGroups(id: string) {
    httpTesting
      .match((req) => req.url.endsWith(`/services/${id}/link-variables`))
      .forEach((req) => req.flush(GROUPS));
  }

  it('shows a stored link by the target name with the variables of its ticked groups', () => {
    const fixture = render([{ service: 'db-1', groups: ['connection'] }]);
    flushGroups('db-1');
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('[data-testid="link-service"]')?.textContent).toContain('database-1');
    expect(el.textContent).toContain('BLCKS_DATABASE_1_HOST');
    // the admin group was not ticked, so its variables are not part of the link
    expect(el.textContent).not.toContain('BLCKS_DATABASE_1_ADMIN_USER');
  });

  it('offers only the linkable types, without the edited service and what is linked already', () => {
    const fixture = render([{ service: 'db-1', groups: ['connection'] }]);
    flushGroups('db-1');
    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('.btn-outline-primary')!
      .click();
    fixture.detectChanges();

    const options = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLOptionElement>('select option'),
    ).map((option) => option.value);

    // the placeholder, then database-2: not the java-spring app itself, not the page, not database-1
    expect(options).toEqual(['', 'db-2']);
  });

  it('stops offering a service once it is linked, and offers it again once removed', () => {
    const fixture = render();
    const el = fixture.nativeElement as HTMLElement;
    const options = () =>
      Array.from(el.querySelectorAll<HTMLOptionElement>('select option')).map((o) => o.value);

    el.querySelector<HTMLButtonElement>('.btn-outline-primary')!.click();
    fixture.detectChanges();
    expect(options()).toEqual(['', 'db-1', 'db-2']);
    const select = el.querySelector<HTMLSelectElement>('select')!;
    select.value = 'db-1';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    flushGroups('db-1');
    fixture.detectChanges();
    el.querySelectorAll<HTMLInputElement>('[data-testid="link-group"] input')[0].click();
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('.btn-primary')!.click();
    fixture.detectChanges();

    // reopened, the picker no longer offers what was just linked
    el.querySelector<HTMLButtonElement>('.btn-outline-primary')!.click();
    fixture.detectChanges();
    expect(options()).toEqual(['', 'db-2']);
    el.querySelector<HTMLButtonElement>('.modal-footer .btn-secondary')!.click();
    fixture.detectChanges();

    el.querySelector<HTMLButtonElement>('.btn-outline-danger')!.click();
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('.btn-outline-primary')!.click();
    fixture.detectChanges();
    expect(options()).toEqual(['', 'db-1', 'db-2']);
  });

  it('adds a link with the ticked groups without saving it, so the form has to be submitted', () => {
    const fixture = render();
    const host = fixture.componentInstance;
    const el = fixture.nativeElement as HTMLElement;

    el.querySelector<HTMLButtonElement>('.btn-outline-primary')!.click();
    fixture.detectChanges();
    const select = el.querySelector<HTMLSelectElement>('select')!;
    select.value = 'db-1';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    flushGroups('db-1');
    fixture.detectChanges();

    // the dialog shows what each group carries, and marks a password as such
    expect(el.textContent).toContain('BLCKS_DATABASE_1_ADMIN_PASSWORD');
    expect(el.textContent).toContain('secret');

    const boxes = el.querySelectorAll<HTMLInputElement>('[data-testid="link-group"] input');
    boxes[1].click();
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('.btn-primary')!.click();
    fixture.detectChanges();

    expect(host.control.value).toEqual([{ service: 'db-1', groups: ['admin'] }]);
    expect(host.control.dirty).toBe(true);
    expect(el.querySelector('[data-testid="link-dialog"]')).toBeNull();
  });

  /** Link stays enabled and says what the choice still needs (FRONTEND.md). */
  it('says what is missing and adds nothing when Link is selected before a group is ticked', () => {
    const fixture = render();
    const host = fixture.componentInstance;
    const el = fixture.nativeElement as HTMLElement;

    el.querySelector<HTMLButtonElement>('.btn-outline-primary')!.click();
    fixture.detectChanges();
    const link = el.querySelector<HTMLButtonElement>('.modal-footer .btn-primary')!;
    expect(link.disabled).toBe(false);

    link.click();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="link-dialog"] [role="alert"]')?.textContent).toContain(
      'Select a service and at least one variable group.',
    );
    expect(host.control.value ?? []).toEqual([]);

    // a complete choice clears the line and links
    const select = el.querySelector<HTMLSelectElement>('select')!;
    select.value = 'db-1';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    flushGroups('db-1');
    fixture.detectChanges();
    el.querySelectorAll<HTMLInputElement>('[data-testid="link-group"] input')[0].click();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="link-dialog"] [role="alert"]')).toBeNull();
  });

  function addLink(el: HTMLElement): HTMLButtonElement {
    return el.querySelector<HTMLButtonElement>('.btn-outline-primary')!;
  }

  /** A disabled Add link says why (FRONTEND.md), in one of two ways. */
  it('says every linkable service is linked already when nothing is left to link', () => {
    const fixture = render([
      { service: 'db-1', groups: ['connection'] },
      { service: 'db-2', groups: ['connection'] },
    ]);
    flushGroups('db-1');
    flushGroups('db-2');
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    expect(addLink(el).disabled).toBe(true);
    expect(el.textContent).toContain('Every service that can be linked is linked already.');
  });

  it('says there is no service to link when none of a linkable type exists', () => {
    const fixture = TestBed.createComponent(TestHost);
    fixture.detectChanges();
    httpTesting
      .match((req) => req.url.endsWith('/services'))
      .forEach((req) =>
        req.flush(pageOf(SERVICES.filter((s) => s.type !== 'postgresql-standalone'))),
      );
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    expect(addLink(el).disabled).toBe(true);
    expect(el.textContent).toContain(
      'There is no PostgreSQL service to link yet. Create one first.',
    );
  });

  it('says nothing while there is something to link', () => {
    const el = render().nativeElement as HTMLElement;
    expect(addLink(el).disabled).toBe(false);
    expect(el.textContent).not.toContain('Create one first.');
    expect(el.textContent).not.toContain('is linked already');
  });

  it('removes a link', () => {
    const fixture = render([{ service: 'db-1', groups: ['connection'] }]);
    flushGroups('db-1');
    fixture.detectChanges();

    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('.btn-outline-danger')!
      .click();
    fixture.detectChanges();

    expect(fixture.componentInstance.control.value).toEqual([]);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[data-testid="no-links"]'),
    ).not.toBeNull();
  });
});
