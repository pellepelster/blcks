import { TestBed } from '@angular/core/testing';
import { FormArray, FormBuilder } from '@angular/forms';

import { KeyValueEditor } from './key-value-editor';
import { KeyValueConfigurationOption } from '../../api';

const option: KeyValueConfigurationOption = {
  attribute: 'environment',
  type: 'keyvalue',
  required: false,
  keyLabel: 'Name',
  readonly: false,
  valueLabel: 'Value',
};

describe('KeyValueEditor', () => {
  let fb: FormBuilder;

  beforeEach(async () => {
    fb = new FormBuilder();
    await TestBed.configureTestingModule({
      imports: [KeyValueEditor],
    }).compileComponents();
  });

  function createEditor(array: FormArray) {
    const fixture = TestBed.createComponent(KeyValueEditor);
    fixture.componentRef.setInput('option', option);
    fixture.componentRef.setInput('array', array);
    fixture.detectChanges();
    return fixture;
  }

  it('shows an empty-state message when there are no rows', () => {
    const fixture = createEditor(fb.array([]));
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('No entries yet.');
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
    expect(el.querySelectorAll('input').length).toBe(2);
  });

  it('removes the row at the clicked index', () => {
    const array = fb.array([
      fb.group({ key: fb.control('FOO'), value: fb.control('bar') }),
      fb.group({ key: fb.control('BAZ'), value: fb.control('qux') }),
    ]);
    const fixture = createEditor(array);
    const el = fixture.nativeElement as HTMLElement;

    const remove = el.querySelector('button[aria-label="Remove entry"]') as HTMLButtonElement;
    remove.click();
    fixture.detectChanges();

    expect(array.length).toBe(1);
    expect(array.at(0).get('key')!.value).toBe('BAZ');
  });

  it('reflects typed input into the bound array controls', () => {
    const array = fb.array([fb.group({ key: fb.control(''), value: fb.control('') })]);
    const fixture = createEditor(array);
    const inputs = (fixture.nativeElement as HTMLElement).querySelectorAll('input');

    const keyInput = inputs[0] as HTMLInputElement;
    keyInput.value = 'FOO';
    keyInput.dispatchEvent(new Event('input'));

    expect(array.at(0).get('key')!.value).toBe('FOO');
  });
});
