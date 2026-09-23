import { vi } from 'vitest';

import { Injectable } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { Observable, of, throwError } from 'rxjs';

import { DropdownChoice, EnvironmentEntityListConfigurationOption } from '../../api';
import { EntitySource, provideEntitySource } from '../entity-source/entity-source';
import {
  EnvironmentEntityListSelect,
  EnvironmentEntityValue,
} from './environment-entity-list-select';

@Injectable()
class StubDomains implements EntitySource {
  choices(): Observable<DropdownChoice[]> {
    return of([
      { label: 'example.com', name: 'domain-1' },
      { label: 'other.example.org', name: 'domain-2' },
    ]);
  }
}

@Injectable()
class StubEnvironments implements EntitySource {
  choices(): Observable<DropdownChoice[]> {
    return of([
      { label: 'default', name: 'environment-1' },
      { label: 'staging', name: 'environment-2' },
    ]);
  }
}

@Injectable()
class FailingSource implements EntitySource {
  choices(): Observable<DropdownChoice[]> {
    return throwError(() => new Error('nope'));
  }
}

function option(entity: string): EnvironmentEntityListConfigurationOption {
  return {
    type: 'environmententitylist',
    attribute: 'domains',
    entity,
    title: 'Domains',
    required: false,
    readonly: false,
  };
}

describe('EnvironmentEntityListSelect', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EnvironmentEntityListSelect],
      providers: [
        provideEntitySource('domains', StubDomains),
        provideEntitySource('environments', StubEnvironments),
        provideEntitySource('failing', FailingSource),
        StubDomains,
        StubEnvironments,
        FailingSource,
      ],
    }).compileComponents();
  });

  function render(
    entity: string,
    control = new FormControl<unknown>([
      { entity: 'domain-1', environment: 'environment-1' } satisfies EnvironmentEntityValue,
    ]),
  ) {
    const fixture = TestBed.createComponent(EnvironmentEntityListSelect);
    fixture.componentRef.setInput('option', option(entity));
    fixture.componentRef.setInput('field', 'domains');
    fixture.componentRef.setInput('control', control);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement, control };
  }

  it('renders a row of two selects per assignment', () => {
    const { el } = render('domains');

    const selects = el.querySelectorAll('select');
    expect(selects.length).toBe(2);
    expect((selects[0] as HTMLSelectElement).value).toBe('domain-1');
    expect((selects[1] as HTMLSelectElement).value).toBe('environment-1');
  });

  it('leaves out an entity another row already took', () => {
    const { el } = render(
      'domains',
      new FormControl<unknown>([
        { entity: 'domain-1', environment: 'environment-1' },
        { entity: '', environment: '' },
      ]),
    );

    const selects = el.querySelectorAll('select');
    // the second row's entity picker: the placeholder plus the one domain still free
    expect(selects[2].querySelectorAll('option').length).toBe(2);
    expect(selects[2].textContent).not.toContain('example.com,');
  });

  it('adds an empty row and writes it back to the control', () => {
    const { fixture, el, control } = render('domains', new FormControl<unknown>([]));

    expect(el.textContent).toContain('No entries yet.');

    // found by its label: every add-row button reads "+ Add" (FRONTEND.md)
    const add = Array.from(el.querySelectorAll('button')).find(
      (button) => button.textContent?.trim() === '+ Add',
    ) as HTMLButtonElement;
    add.click();
    fixture.detectChanges();

    expect(control.value).toEqual([{ entity: '', environment: '' }]);
    expect(el.querySelectorAll('select').length).toBe(2);
  });

  it('removes a row', () => {
    const { fixture, el, control } = render('domains');

    el.querySelector<HTMLButtonElement>('.btn-outline-danger')!.click();
    fixture.detectChanges();

    expect(control.value).toEqual([]);
    expect(el.textContent).toContain('No entries yet.');
  });

  it('shows a hint when no source is registered, and names the entity in the console', () => {
    const logged = vi.spyOn(console, 'error').mockImplementation(() => {});

    const { el } = render('unregistered');

    expect(el.textContent).toContain('This list cannot be shown.');
    expect(el.textContent).not.toContain('unregistered');
    expect(el.querySelector('select')).toBeNull();
    expect(logged).toHaveBeenCalledWith(expect.stringContaining("'unregistered'"));
  });

  it('shows an error state when a source fails', () => {
    const { el } = render('failing');

    expect(el.textContent).toContain('Could not load the entries.');
  });
});
