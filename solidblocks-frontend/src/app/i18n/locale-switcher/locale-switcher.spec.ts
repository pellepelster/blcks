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

  function button(fixture: ReturnType<typeof create>, locale: string) {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      `[data-locale="${locale}"]`,
    )!;
  }

  afterEach(() => {
    localStorage.removeItem(LOCALE_STORAGE_KEY);
    TestBed.inject(Translations).setLocale('en');
  });

  it('offers every supported locale', () => {
    const buttons = (create().nativeElement as HTMLElement).querySelectorAll('[data-locale]');
    expect(Array.from(buttons).map((b) => b.getAttribute('data-locale'))).toEqual(['en', 'de']);
  });

  it('marks the active locale as pressed', () => {
    const fixture = create();
    expect(button(fixture, 'en').getAttribute('aria-pressed')).toBe('true');
    expect(button(fixture, 'de').getAttribute('aria-pressed')).toBe('false');
  });

  it('names each language in its own language, so a reader recognises theirs', () => {
    const fixture = create();
    expect(button(fixture, 'en').getAttribute('aria-label')).toBe('English');
    expect(button(fixture, 'de').getAttribute('aria-label')).toBe('Deutsch');
  });

  it('switches the locale when a language is picked', async () => {
    const fixture = create();
    button(fixture, 'de').click();
    await fixture.whenStable();

    expect(TestBed.inject(Translations).locale()).toBe('de');
    expect(button(fixture, 'de').getAttribute('aria-pressed')).toBe('true');
  });

  it('remembers the pick, so it survives a reload', () => {
    button(create(), 'de').click();
    expect(localStorage.getItem(LOCALE_STORAGE_KEY)).toBe('de');
  });
});
