import { TestBed } from '@angular/core/testing';

import { Checkbox } from './checkbox';

describe('Checkbox', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Checkbox],
    }).compileComponents();
  });

  function createCheckbox(label = '') {
    const fixture = TestBed.createComponent(Checkbox);
    fixture.componentRef.setInput('field', 'tls');
    fixture.componentRef.setInput('label', label);
    fixture.detectChanges();
    return fixture;
  }

  it('renders the label', () => {
    const fixture = createCheckbox('TLS enabled');
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('label')?.textContent).toContain('TLS enabled');
  });

  it('propagates toggling through the registered change callback', () => {
    const fixture = createCheckbox();
    let changed: boolean | undefined;
    fixture.componentInstance.registerOnChange((value: boolean) => (changed = value));

    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    input.checked = true;
    input.dispatchEvent(new Event('change'));
    expect(changed).toBe(true);

    input.checked = false;
    input.dispatchEvent(new Event('change'));
    expect(changed).toBe(false);
  });

  it('reflects a value written through the ControlValueAccessor', () => {
    const fixture = createCheckbox();
    fixture.componentInstance.writeValue(true);
    fixture.detectChanges();
    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    expect(input.checked).toBe(true);

    fixture.componentInstance.writeValue(null);
    fixture.detectChanges();
    expect(input.checked).toBe(false);
  });

  it('renders disabled when the disabled state is set', () => {
    const fixture = createCheckbox();
    fixture.componentInstance.setDisabledState(true);
    fixture.detectChanges();
    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    expect(input.disabled).toBe(true);
  });
});
