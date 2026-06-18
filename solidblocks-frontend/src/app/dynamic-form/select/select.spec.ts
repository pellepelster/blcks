import { TestBed } from '@angular/core/testing';

import { Select } from './select';

describe('Select', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [Select] }).compileComponents();
  });

  it('reflects a pre-populated value as the selected option', () => {
    const fixture = TestBed.createComponent(Select);
    fixture.componentRef.setInput('field', 'version');
    fixture.componentRef.setInput('choices', [
      { label: 'PostgreSQL 16', name: '16' },
      { label: 'PostgreSQL 15', name: '15' },
    ]);

    // a control value set before the first render (the editor case) must still be selected
    fixture.componentInstance.writeValue('16');
    fixture.detectChanges();

    const select = fixture.nativeElement.querySelector('select') as HTMLSelectElement;
    expect(select.value).toBe('16');
  });
});
