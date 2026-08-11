import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';

import { Input } from './input';
import { ErrorMessageResponse } from '../../api';

describe('Input', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Input],
    }).compileComponents();
  });

  function createInput(field: string, errors: ErrorMessageResponse[] = [], label = '') {
    const fixture = TestBed.createComponent(Input);
    fixture.componentRef.setInput('field', field);
    fixture.componentRef.setInput('errors', errors);
    fixture.componentRef.setInput('label', label);
    fixture.detectChanges();
    return fixture;
  }

  it('renders the label', () => {
    const fixture = createInput('name', [], 'Name');
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('label')?.textContent).toContain('Name');
  });

  it('shows no error styling when there are no errors', () => {
    const fixture = createInput('name');
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('input')?.classList.contains('is-invalid')).toBe(false);
    expect(el.querySelector('.invalid-feedback')).toBeNull();
  });

  it('marks the input invalid and shows the matching error message', () => {
    const fixture = createInput('name', [
      { code: 'INVALID_NAME', field: 'name', message: "name must be 'foo-bar'" },
    ]);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('input')?.classList.contains('is-invalid')).toBe(true);
    expect(el.querySelector('.invalid-feedback')?.textContent).toContain("name must be 'foo-bar'");
  });

  it('ignores errors that belong to other fields', () => {
    const fixture = createInput('email', [
      { code: 'INVALID_NAME', field: 'name', message: "name must be 'foo-bar'" },
    ]);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('input')?.classList.contains('is-invalid')).toBe(false);
    expect(el.querySelector('.invalid-feedback')).toBeNull();
  });

  it('reflects a value written through the ControlValueAccessor', () => {
    const fixture = createInput('name');
    fixture.componentInstance.writeValue('foo-bar');
    fixture.detectChanges();
    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    expect(input.value).toBe('foo-bar');
  });

  it('propagates user input through the registered change callback', () => {
    const fixture = createInput('name');
    let changed: string | undefined;
    fixture.componentInstance.registerOnChange((value: string) => (changed = value));

    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    input.value = 'foo-bar';
    input.dispatchEvent(new Event('input'));

    expect(changed).toBe('foo-bar');
  });

  it('surfaces a required error only once the bound control is invalid and touched', () => {
    @Component({
      imports: [Input, ReactiveFormsModule],
      template: `<blcks-input field="name" [formControl]="control" />`,
    })
    class Host {
      readonly control = new FormControl('', Validators.required);
    }

    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    // invalid but untouched: no error shown yet
    expect(el.querySelector('input')?.classList.contains('is-invalid')).toBe(false);
    expect(el.querySelector('.invalid-feedback')).toBeNull();

    fixture.componentInstance.control.markAsTouched();
    fixture.detectChanges();

    expect(el.querySelector('input')?.classList.contains('is-invalid')).toBe(true);
    expect(el.querySelector('.invalid-feedback')?.textContent).toContain('required');

    fixture.componentInstance.control.setValue('db');
    fixture.detectChanges();

    expect(el.querySelector('input')?.classList.contains('is-invalid')).toBe(false);
  });
});
