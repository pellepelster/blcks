import { TestBed } from '@angular/core/testing';
import { FormArray, FormBuilder } from '@angular/forms';

import { TypedKeyValueEditor } from './typed-key-value-editor';
import { TypedKeyValueConfigurationOption } from '../../api';

const option: TypedKeyValueConfigurationOption = {
  attribute: 'settings',
  type: 'typedkeyvalue',
  required: false,
  readonly: false,
  keyLabel: 'Setting',
  valueLabel: 'Value',
  keys: [
    {
      type: 'boolean',
      attribute: 'debug',
      title: 'Debug output',
      required: false,
      readonly: false,
    },
    { type: 'text', attribute: 'prefix', required: false, readonly: false },
    {
      type: 'choice',
      display: 'dropdown',
      attribute: 'logLevel',
      title: 'Log level',
      choices: [
        { label: 'Info', name: 'info' },
        { label: 'Debug', name: 'debug' },
      ],
      required: false,
      readonly: false,
    },
  ],
};

describe('TypedKeyValueEditor', () => {
  let fb: FormBuilder;

  beforeEach(async () => {
    fb = new FormBuilder();
    await TestBed.configureTestingModule({
      imports: [TypedKeyValueEditor],
    }).compileComponents();
  });

  function createEditor(array: FormArray) {
    const fixture = TestBed.createComponent(TypedKeyValueEditor);
    fixture.componentRef.setInput('option', option);
    fixture.componentRef.setInput('array', array);
    fixture.detectChanges();
    return fixture;
  }

  function rowGroup(key = '', value: unknown = '') {
    return fb.group({ key: fb.control(key), value: fb.control(value) });
  }

  function keySelect(fixture: ReturnType<typeof createEditor>, row = 0): HTMLSelectElement {
    const selects = (fixture.nativeElement as HTMLElement).querySelectorAll(
      'select[aria-label="Setting"]',
    );
    return selects[row] as HTMLSelectElement;
  }

  function pickKey(fixture: ReturnType<typeof createEditor>, key: string, row = 0) {
    const select = keySelect(fixture, row);
    select.value = key;
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  it('shows an empty-state message when there are no rows', () => {
    const fixture = createEditor(fb.array([]));
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('No entries yet.');
  });

  it('appends a row to the bound array when Add is clicked', () => {
    const array = fb.array([]);
    const fixture = createEditor(array);
    const el = fixture.nativeElement as HTMLElement;

    const add = Array.from(el.querySelectorAll('button')).find(
      (button) => button.textContent?.trim() === '+ Add',
    ) as HTMLButtonElement;
    add.click();
    fixture.detectChanges();

    expect(array.length).toBe(1);
  });

  it('removes the row at the clicked index', () => {
    const array = fb.array([rowGroup('debug', true), rowGroup('prefix', 'app')]);
    const fixture = createEditor(array);

    const remove = (fixture.nativeElement as HTMLElement).querySelector(
      'button[aria-label="Remove entry"]',
    ) as HTMLButtonElement;
    remove.click();
    fixture.detectChanges();

    expect(array.length).toBe(1);
    expect(array.at(0).get('key')!.value).toBe('prefix');
  });

  it('shows the key title in the dropdown, falling back to the raw key', () => {
    const fixture = createEditor(fb.array([rowGroup()]));
    const labels = Array.from(keySelect(fixture).options).map((entry) => entry.textContent?.trim());
    expect(labels).toEqual(['Select...', 'Debug output', 'prefix', 'Log level']);
  });

  it('switches the value control to match the picked key type', () => {
    const array = fb.array([rowGroup()]);
    const fixture = createEditor(array);
    const el = fixture.nativeElement as HTMLElement;

    pickKey(fixture, 'debug');
    expect(el.querySelector('input[type="checkbox"]')).not.toBeNull();

    pickKey(fixture, 'logLevel');
    expect(el.querySelector('input[type="checkbox"]')).toBeNull();
    expect(el.querySelectorAll('select').length).toBe(2);

    pickKey(fixture, 'prefix');
    expect(el.querySelector('input[type="text"]')).not.toBeNull();
  });

  it('resets the value to the picked key type default when the key changes', () => {
    const array = fb.array([rowGroup('prefix', 'app')]);
    const fixture = createEditor(array);

    pickKey(fixture, 'debug');

    expect(array.at(0).get('key')!.value).toBe('debug');
    expect(array.at(0).get('value')!.value).toBe(false);
  });

  it('hides keys already used by other rows from a row dropdown', () => {
    const array = fb.array([rowGroup('debug', true), rowGroup()]);
    const fixture = createEditor(array);

    const labels = Array.from(keySelect(fixture, 1).options).map((entry) =>
      entry.textContent?.trim(),
    );
    expect(labels).toEqual(['Select...', 'prefix', 'Log level']);
  });

  it('disables Add when every predefined key is used', () => {
    const array = fb.array([
      rowGroup('debug', true),
      rowGroup('prefix', 'app'),
      rowGroup('logLevel', 'info'),
    ]);
    const fixture = createEditor(array);

    const add = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find(
      (button) => button.textContent?.trim() === '+ Add',
    ) as HTMLButtonElement;
    expect(add.disabled).toBe(true);
    // and says why, as list-option does
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Every key is set already.',
    );
  });
});
