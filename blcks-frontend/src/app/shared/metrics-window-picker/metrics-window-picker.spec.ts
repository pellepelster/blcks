import { ComponentFixture, TestBed } from '@angular/core/testing';

import { MetricsWindowPicker } from './metrics-window-picker';

describe('MetricsWindowPicker', () => {
  let fixture: ComponentFixture<MetricsWindowPicker>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [MetricsWindowPicker] }).compileComponents();
    fixture = TestBed.createComponent(MetricsWindowPicker);
  });

  function render(choices: { key: string; label: string }[], selected: string | null) {
    fixture.componentRef.setInput('choices', choices);
    fixture.componentRef.setInput('selected', selected);
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).querySelector('select') as HTMLSelectElement;
  }

  const windows = [
    { key: '15m', label: '15 minutes' },
    { key: '24h', label: '24 hours' },
  ];

  it('names the windows in the language of the reader and marks the one that is read', () => {
    const select = render(windows, '24h');

    expect(Array.from(select.options).map((o) => o.textContent?.trim())).toEqual([
      '15 minutes',
      '24 hours',
    ]);
    expect(select.value).toBe('24h');
  });

  /** The config names its windows in its own words; a key the catalog knows is translated. */
  it('falls back to the label the config carries for a window it does not know', () => {
    const select = render([{ key: '90d', label: '90 days' }], '90d');

    expect(select.options[0].textContent?.trim()).toBe('90 days');
  });

  /**
   * A tab reads its windows from the config, so it has none to mark until that answers. The
   * browser shows the first option of a select that marks none, which is what the reader sees;
   * the picker invents no choice of its own, and the tab asks for nothing until it has one.
   */
  it('shows the first window while none is picked, and reports nothing', () => {
    const picked: string[] = [];
    fixture.componentRef.setInput('choices', windows);
    fixture.componentRef.setInput('selected', null);
    fixture.detectChanges();
    fixture.componentInstance.selectedChange.subscribe((value) => picked.push(value));
    fixture.detectChanges();

    const select = (fixture.nativeElement as HTMLElement).querySelector(
      'select',
    ) as HTMLSelectElement;
    expect(select.value).toBe('15m');
    expect(picked).toEqual([]);
  });

  it('reports the window that was picked', () => {
    const select = render(windows, '15m');
    const picked: string[] = [];
    fixture.componentInstance.selectedChange.subscribe((value) => picked.push(value));

    select.value = '24h';
    select.dispatchEvent(new Event('change'));

    expect(picked).toEqual(['24h']);
  });
});
