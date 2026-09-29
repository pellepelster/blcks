import { vi } from 'vitest';

import { Injectable } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { Observable, of, throwError } from 'rxjs';

import { DropdownChoice } from '../../api';
import { EntitySource, provideEntitySource } from '../entity-source/entity-source';
import { EntityListSelect } from './entity-list-select';

@Injectable()
class StubSource implements EntitySource {
  choices(): Observable<DropdownChoice[]> {
    return of([
      { label: 'example.com', name: 'domain-1' },
      { label: 'other.example.org', name: 'domain-2' },
    ]);
  }
}

@Injectable()
class FailingSource implements EntitySource {
  choices(): Observable<DropdownChoice[]> {
    return throwError(() => new Error('nope'));
  }
}

describe('EntityListSelect', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EntityListSelect],
      providers: [
        provideEntitySource('domains', StubSource),
        provideEntitySource('failing', FailingSource),
        StubSource,
        FailingSource,
      ],
    }).compileComponents();
  });

  function render(entity: string, control = new FormControl<string[]>(['domain-1'])): HTMLElement {
    const fixture = TestBed.createComponent(EntityListSelect);
    fixture.componentRef.setInput('label', 'Domains');
    fixture.componentRef.setInput('field', 'domains');
    fixture.componentRef.setInput('entity', entity);
    fixture.componentRef.setInput('control', control);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders the source choices as a tag select with the selected entities', () => {
    const el = render('domains');

    expect(el.querySelector('blcks-tag-select')).not.toBeNull();
    expect(el.textContent).toContain('Domains');
    expect(el.textContent).toContain('example.com');
  });

  // as the custom control host does: the reader is told the list cannot be shown, and the
  // entity kind nothing was registered for goes to the console
  it('shows a hint when no source is registered, and names the entity in the console', () => {
    const logged = vi.spyOn(console, 'error').mockImplementation(() => {});

    const el = render('unregistered');

    expect(el.textContent).toContain('This list cannot be shown.');
    expect(el.textContent).not.toContain('unregistered');
    expect(el.querySelector('blcks-tag-select')).toBeNull();
    expect(logged).toHaveBeenCalledWith(expect.stringContaining("'unregistered'"));
  });

  it('shows an error state when the source fails', () => {
    const el = render('failing');

    expect(el.textContent).toContain('Could not load the entries for Domains');
  });
});
