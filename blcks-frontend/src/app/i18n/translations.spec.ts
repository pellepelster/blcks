import { Component, inject } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { LOCALE_STORAGE_KEY } from './locale';
import { Translations } from './translations';

@Component({
  selector: 'blcks-translations-host',
  template: '<span>{{ t().domains.view.subtitle }}</span>',
})
class TranslationsHost {
  protected readonly t = inject(Translations).messages;
}

describe('Translations', () => {
  function translations() {
    return TestBed.inject(Translations);
  }

  afterEach(() => translations().setLocale('en'));

  it('serves the English catalog by default', () => {
    expect(translations().messages().domains.view.subtitle).toBe(
      'Serves one service in one environment.',
    );
  });

  it('serves the German catalog after switching the locale', () => {
    translations().setLocale('de');
    expect(translations().messages().domains.view.subtitle).toBe(
      'Verweist auf einen Service in einer Umgebung.',
    );
  });

  it('keeps the document language attribute in sync with the locale', () => {
    translations().setLocale('de');
    expect(document.documentElement.lang).toBe('de');
    translations().setLocale('en');
    expect(document.documentElement.lang).toBe('en');
  });

  it('formats plurals in the active locale', () => {
    const service = translations();
    expect(service.plural(service.messages().domains.listOverview.count, 2)).toBe('2 domains');
    service.setLocale('de');
    expect(service.plural(service.messages().domains.listOverview.count, 2)).toBe('2 Domains');
  });

  it('resolves the startup locale from the Keycloak locale claim', () => {
    translations().initialize('de-AT');
    expect(translations().locale()).toBe('de');
  });

  it('remembers a chosen locale but not one merely applied', () => {
    translations().setLocale('de');
    expect(localStorage.getItem(LOCALE_STORAGE_KEY)).toBeNull();

    translations().choose('de');
    expect(localStorage.getItem(LOCALE_STORAGE_KEY)).toBe('de');
    localStorage.removeItem(LOCALE_STORAGE_KEY);
  });

  // The regression this whole design exists to avoid: a pure pipe would memoize on
  // its key and keep rendering the previous locale's text.
  it('re-renders a template when the locale changes, without recreating the component', async () => {
    const fixture = TestBed.createComponent(TranslationsHost);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    expect(element.textContent).toContain('Serves one service');

    translations().setLocale('de');
    await fixture.whenStable();

    expect(element.textContent).toContain('Verweist auf');
  });
});
