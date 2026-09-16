import { TestBed } from '@angular/core/testing';

import { HELP_OPEN_STORAGE_KEY, HelpContext } from './help-context';

describe('HelpContext', () => {
  beforeEach(() => localStorage.removeItem(HELP_OPEN_STORAGE_KEY));

  function context(): HelpContext {
    TestBed.configureTestingModule({});
    return TestBed.inject(HelpContext);
  }

  it('starts closed and remembers the toggle', () => {
    const help = context();
    expect(help.open()).toBe(false);

    help.toggle();
    expect(help.open()).toBe(true);
    expect(localStorage.getItem(HELP_OPEN_STORAGE_KEY)).toBe('true');

    help.hide();
    expect(help.open()).toBe(false);
    expect(localStorage.getItem(HELP_OPEN_STORAGE_KEY)).toBe('false');
  });

  it('starts open when the reader kept it open', () => {
    localStorage.setItem(HELP_OPEN_STORAGE_KEY, 'true');
    expect(context().open()).toBe(true);
  });

  it('is available once a view or a tab declared help', () => {
    const help = context();
    expect(help.available()).toBe(false);

    help.tab.set({ label: 'Logs', help: { summary: 'lines' } });
    expect(help.available()).toBe(true);

    help.tab.set(null);
    help.view.set({ summary: 'a thing' });
    expect(help.available()).toBe(true);
  });
});
