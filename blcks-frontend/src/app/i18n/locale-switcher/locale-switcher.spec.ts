import { TestBed } from '@angular/core/testing';

import { LocaleSwitcher } from './locale-switcher';
import { LOCALE_STORAGE_KEY } from '../locale';
import { Translations } from '../translations';

describe('LocaleSwitcher', () => {
  function create() {
    const fixture = TestBed.createComponent(LocaleSwitcher);
    fixture.detectChanges();
    return fixture;
  }

  function button(fixture: ReturnType<typeof create>) {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '[data-locale]',
    )!;
  }

  afterEach(() => {
    localStorage.removeItem(LOCALE_STORAGE_KEY);
    TestBed.inject(Translations).setLocale('en');
  });

  it('offers only the language it would switch to', () => {
    const fixture = create();
    const buttons = (fixture.nativeElement as HTMLElement).querySelectorAll('[data-locale]');
    expect(Array.from(buttons).map((b) => b.getAttribute('data-locale'))).toEqual(['de']);
  });

  it('names the other language in its own language, so a reader recognises theirs', () => {
    expect(button(create()).getAttribute('aria-label')).toBe('Deutsch');
  });

  it('shows the other language flag', () => {
    expect(button(create()).querySelector('img')!.getAttribute('src')).toBe('img/flags/de.svg');
  });

  it('toggles the locale when clicked', async () => {
    const fixture = create();
    button(fixture).click();
    await fixture.whenStable();

    expect(TestBed.inject(Translations).locale()).toBe('de');
    expect(button(fixture).getAttribute('data-locale')).toBe('en');
  });

  it('remembers the pick, so it survives a reload', async () => {
    const fixture = create();
    button(fixture).click();
    await fixture.whenStable();

    expect(localStorage.getItem(LOCALE_STORAGE_KEY)).toBe('de');
  });
});
