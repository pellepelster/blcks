import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { of } from 'rxjs';

import { LinkableServiceVariablesResponse, ServicesControllerService } from '../../api';
import { ServiceLinkVariablesControl } from './service-link-variables-control';

const groups: LinkableServiceVariablesResponse[] = [
  {
    link: 'id-1',
    name: 'db',
    variables: [
      { name: 'host', description: 'Database host' },
      { name: 'port', description: 'Database port' },
    ],
  },
];

describe('ServiceLinkVariablesControl', () => {
  let requestedType: string | undefined;

  function create(stored: unknown = null) {
    requestedType = undefined;
    TestBed.configureTestingModule({
      imports: [ServiceLinkVariablesControl],
      providers: [
        {
          provide: ServicesControllerService,
          useValue: {
            linkVariables: (type: string) => {
              requestedType = type;
              return of(groups);
            },
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(ServiceLinkVariablesControl);
    const control = new FormControl(stored);
    fixture.componentRef.setInput('option', {
      attribute: 'linkVars',
      type: 'service-link-variables',
      required: false,
    });
    fixture.componentRef.setInput('control', control);
    fixture.componentRef.setInput('field', 'linkVars');
    fixture.componentRef.setInput('serviceType', 'docker');
    fixture.detectChanges();
    return { fixture, control, el: fixture.nativeElement as HTMLElement };
  }

  function clickAdd(el: HTMLElement) {
    const add = Array.from(el.querySelectorAll('button')).find(
      (b) => b.textContent?.trim() === 'Add',
    ) as HTMLButtonElement;
    add.click();
  }

  it('fetches the hierarchy for the configured type and renders an optgroup per service', () => {
    const { fixture, el } = create();
    clickAdd(el);
    fixture.detectChanges();

    expect(requestedType).toBe('docker');
    const optgroups = el.querySelectorAll('optgroup');
    expect(optgroups.length).toBe(1);
    expect(optgroups[0].getAttribute('label')).toBe('db');
    const options = el.querySelectorAll('optgroup option');
    expect(options.length).toBe(2);
    expect(options[0].textContent).toContain('host — Database host');
  });

  it('produces the { link, variable } list when a variable is selected', () => {
    const { fixture, el, control } = create();
    clickAdd(el);
    fixture.detectChanges();

    const select = el.querySelector('select') as HTMLSelectElement;
    select.value = 'id-1::host';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(control.value).toEqual([{ link: 'id-1', variable: 'host' }]);
  });

  it('pre-fills rows from a stored value and round-trips it', () => {
    const stored = [{ link: 'id-1', variable: 'port', name: 'DB_PORT' }];
    const { el, control } = create(stored);

    const select = el.querySelector('select') as HTMLSelectElement;
    expect(select.value).toBe('id-1::port');
    expect(control.value).toEqual(stored);
  });
});
