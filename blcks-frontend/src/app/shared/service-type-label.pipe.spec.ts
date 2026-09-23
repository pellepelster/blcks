import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { ServiceTypeLabelPipe } from './service-type-label.pipe';
import { Translations } from '../i18n';

@Component({
  imports: [ServiceTypeLabelPipe],
  template: `<span>{{ 'postgresql-standalone' | serviceTypeLabel }}</span>`,
})
class LabelHost {}

describe('ServiceTypeLabelPipe', () => {
  function translations() {
    return TestBed.inject(Translations);
  }

  afterEach(() => translations().setLocale('en'));

  function pipe() {
    return TestBed.runInInjectionContext(() => new ServiceTypeLabelPipe());
  }

  it('names a type the way a reader knows it', () => {
    expect(pipe().transform('java-spring')).toBe('Java Spring');
    expect(pipe().transform('postgresql-standalone')).toBe('PostgreSQL');
    expect(pipe().transform('pages')).toBe('Pages');
    expect(pipe().transform('php-fpm')).toBe('PHP');
    expect(pipe().transform('keycloak-standalone')).toBe('Keycloak');
  });

  /** A type the catalog has not learned yet shows its id rather than nothing at all. */
  it('leaves an unknown type as it arrived', () => {
    expect(pipe().transform('keycloak')).toBe('keycloak');
  });

  /** The names are the product's own, so the German catalog says the same words. */
  it('says the same names in every locale it is asked in', () => {
    translations().setLocale('de');

    expect(pipe().transform('postgresql-standalone')).toBe('PostgreSQL');
  });

  // impure like the other label pipes: a pure one would memoize the previous locale's word
  it('re-renders in the host view when the locale changes', () => {
    const fixture = TestBed.createComponent(LabelHost);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('PostgreSQL');

    translations().setLocale('de');
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('PostgreSQL');
  });
});
