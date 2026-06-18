import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { of } from 'rxjs';

import { DropdownChoice, ServicesControllerService } from '../../api';
import { ServiceLinkControl } from './service-link-control';

describe('ServiceLinkControl', () => {
  let requestedType: string | undefined;

  function create(choices: DropdownChoice[]) {
    requestedType = undefined;
    TestBed.configureTestingModule({
      imports: [ServiceLinkControl],
      providers: [
        {
          provide: ServicesControllerService,
          useValue: {
            linkableServices: (type: string) => {
              requestedType = type;
              return of(choices);
            },
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(ServiceLinkControl);
    fixture.componentRef.setInput('option', {
      attribute: 'links',
      type: 'service-link',
      required: false,
    });
    fixture.componentRef.setInput('control', new FormControl<string[]>([]));
    fixture.componentRef.setInput('field', 'links');
    fixture.componentRef.setInput('serviceType', 'docker');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('fetches the linkable services for the configured type and renders a tag selector', () => {
    const el = create([
      { label: 'db', name: 'id-1' },
      { label: 'cache', name: 'id-2' },
    ]);
    expect(requestedType).toBe('docker');
    expect(el.querySelector('app-tag-select')).not.toBeNull();
  });

  it('shows an empty message when there are no other services to link to', () => {
    const el = create([]);
    expect(el.textContent).toContain('No other services to link to');
  });
});
