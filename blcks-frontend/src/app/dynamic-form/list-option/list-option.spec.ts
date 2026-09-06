import { TestBed } from '@angular/core/testing';
import { FormArray, FormBuilder, FormGroup } from '@angular/forms';

import { ListConfigurationOption } from '../../api';
import { ConfigOption } from '../config-option/config-option';
import { buildListItemGroup } from '../wizard-form';

/**
 * Rendered through {@link ConfigOption} rather than by importing `ListOption` itself: the two
 * reference each other, and entering the cycle from the inner one leaves the outer undefined
 * while TestBed compiles.
 */
function option(bounds: { minItems?: number; maxItems?: number } = {}): ListConfigurationOption {
  return {
    type: 'list',
    attribute: 'ports',
    title: 'Ports',
    required: false,
    readonly: false,
    lists: [],
    summary: '{port}/{protocol}',
    options: [
      { type: 'number', attribute: 'port', title: 'Port', required: true, readonly: false },
      { type: 'text', attribute: 'protocol', title: 'Protocol', required: true, readonly: false },
    ],
    ...bounds,
  };
}

describe('ListOption', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [ConfigOption] }).compileComponents();
  });

  function render(list: ListConfigurationOption, ports: string[]) {
    const fb = TestBed.inject(FormBuilder);
    const array = new FormArray<FormGroup>(
      ports.map((port) => {
        const item = buildListItemGroup(fb, list);
        item.patchValue({ port, protocol: 'http' });
        return item;
      }),
    );

    const fixture = TestBed.createComponent(ConfigOption);
    fixture.componentRef.setInput('option', list);
    fixture.componentRef.setInput('group', fb.group({ ports: array }));
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    return { fixture, el, array };
  }

  const addButton = (el: HTMLElement) =>
    el.querySelector<HTMLButtonElement>('.btn-outline-primary')!;

  it('offers the add button while the list takes another item', () => {
    const { el } = render(option({ minItems: 1, maxItems: 2 }), ['8080']);

    expect(addButton(el).disabled).toBe(false);
    expect(el.textContent).not.toContain('No more than');
  });

  /** Adding could only be refused by the server, so it is not offered. */
  it('blocks the add button and says why once the list is full', () => {
    const { el } = render(option({ minItems: 1, maxItems: 1 }), ['8080']);

    expect(addButton(el).disabled).toBe(true);
    expect(el.textContent).toContain('No more than 1 can be added.');
  });

  /**
   * The delete button stays live at the minimum: where the maximum is one, removing the item is
   * the only way to replace it. The form says what it is short of instead.
   */
  it('keeps the delete button at the minimum and warns about the short list', () => {
    const { fixture, el, array } = render(option({ minItems: 1, maxItems: 1 }), ['8080']);

    const remove = el.querySelector<HTMLButtonElement>('.btn-outline-danger')!;
    expect(remove.disabled).toBe(false);

    remove.click();
    fixture.detectChanges();

    expect(array.length).toBe(0);
    expect(el.textContent).toContain('At least 1 must be in the list before this can be saved.');
    // emptied, so the one item it takes can be added again
    expect(addButton(el).disabled).toBe(false);
  });

  it('says nothing about bounds for a list that has none', () => {
    const { el } = render(option(), ['8080', '9090']);

    expect(addButton(el).disabled).toBe(false);
    expect(el.textContent).not.toContain('No more than');
    expect(el.textContent).not.toContain('At least');
  });
});
