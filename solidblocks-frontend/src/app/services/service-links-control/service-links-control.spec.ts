import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { of } from 'rxjs';

import {
  LinkableServiceResponse,
  LinkVariableResponse,
  ServicesControllerService,
} from '../../api';
import { ServiceLinksControl } from './service-links-control';

const candidates: LinkableServiceResponse[] = [
  { id: 'id-1', name: 'db', type: 'postgresql' },
  { id: 'id-2', name: 'cache', type: 'redis' },
];

const variablesByType: Record<string, LinkVariableResponse[]> = {
  postgresql: [
    { name: 'host', description: 'Database host' },
    { name: 'password', description: 'Database password' },
  ],
  redis: [{ name: 'url', description: 'Connection url' }],
};

describe('ServiceLinksControl', () => {
  let linkableType: string | undefined;
  const variableCalls: Array<{ type: string; from: string }> = [];

  function create(stored: unknown = null) {
    linkableType = undefined;
    variableCalls.length = 0;
    TestBed.configureTestingModule({
      imports: [ServiceLinksControl],
      providers: [
        {
          provide: ServicesControllerService,
          useValue: {
            linkableServices: (type: string) => {
              linkableType = type;
              return of(candidates);
            },
            linkVariables: (type: string, from: string) => {
              variableCalls.push({ type, from });
              return of(variablesByType[type] ?? []);
            },
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(ServiceLinksControl);
    const control = new FormControl(stored);
    fixture.componentRef.setInput('option', {
      attribute: 'links',
      type: 'service-links',
      required: false,
    });
    fixture.componentRef.setInput('control', control);
    fixture.componentRef.setInput('field', 'links');
    fixture.componentRef.setInput('serviceType', 'docker');
    fixture.detectChanges();
    return { fixture, control, el: fixture.nativeElement as HTMLElement };
  }

  function clickButton(el: HTMLElement, label: string, index = 0) {
    const button = Array.from(el.querySelectorAll('button')).filter(
      (b) => b.textContent?.trim() === label,
    )[index] as HTMLButtonElement;
    button.click();
  }

  function selectAddLink(el: HTMLElement, id: string) {
    const select = el.querySelector('select') as HTMLSelectElement;
    select.value = id;
    select.dispatchEvent(new Event('change'));
  }

  it('fetches linkable services for the configured type and offers them in the add dropdown', () => {
    const { el } = create();

    expect(linkableType).toBe('docker');
    const options = Array.from(el.querySelectorAll('select option')).map((o) =>
      o.textContent?.trim(),
    );
    expect(options).toContain('db');
    expect(options).toContain('cache');
  });

  it('adds a link, looks up its variables and emits the request shape', () => {
    const { fixture, el, control } = create();

    selectAddLink(el, 'id-1');
    fixture.detectChanges();
    clickButton(el, 'Add link');
    fixture.detectChanges();

    expect(variableCalls).toContainEqual({ type: 'postgresql', from: 'docker' });
    expect(control.value).toEqual([{ service: 'id-1', variables: [] }]);

    // the link card shows the target name and its variable choices
    expect(el.textContent).toContain('db');
    clickButton(el, 'Add variable');
    fixture.detectChanges();
    const variableSelect = el.querySelectorAll('select')[0] as HTMLSelectElement;
    variableSelect.value = 'host';
    variableSelect.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    const aliasInput = el.querySelector('input') as HTMLInputElement;
    aliasInput.value = 'DB_HOST';
    aliasInput.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(control.value).toEqual([
      { service: 'id-1', variables: [{ name: 'host', alias: 'DB_HOST' }] },
    ]);
  });

  it('excludes already-linked services from the add dropdown', () => {
    const { fixture, el } = create();

    selectAddLink(el, 'id-1');
    fixture.detectChanges();
    clickButton(el, 'Add link');
    fixture.detectChanges();

    const remaining = Array.from(el.querySelectorAll('select option'))
      .map((o) => o.textContent?.trim())
      .filter((label) => label !== 'Select a service…');
    expect(remaining).toEqual(['cache']);
  });

  it('removes a link', () => {
    const { fixture, el, control } = create();

    selectAddLink(el, 'id-1');
    fixture.detectChanges();
    clickButton(el, 'Add link');
    fixture.detectChanges();
    clickButton(el, 'Remove link');
    fixture.detectChanges();

    expect(control.value).toEqual([]);
  });

  it('pre-fills links and variables from a stored ServiceReferenceResponse value', () => {
    const stored = [
      {
        id: 'id-1',
        name: 'db',
        type: 'postgresql',
        resourceId: 'res-1',
        variables: [{ name: 'password', alias: 'DB_PASS' }],
      },
    ];
    const { el, control } = create(stored);

    expect(variableCalls).toContainEqual({ type: 'postgresql', from: 'docker' });
    expect(el.textContent).toContain('db');
    expect(control.value).toEqual([
      { service: 'id-1', variables: [{ name: 'password', alias: 'DB_PASS' }] },
    ]);
  });
});
