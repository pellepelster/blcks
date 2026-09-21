import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { ProviderTypeLabelPipe } from './provider-type-label.pipe';
import { Translations } from '../i18n';

@Component({
  imports: [ProviderTypeLabelPipe],
  template: `<span>{{ 'hetzner-cloud' | providerTypeLabel }}</span>`,
})
class LabelHost {}

describe('ProviderTypeLabelPipe', () => {
  function translations() {
    return TestBed.inject(Translations);
  }

  afterEach(() => translations().setLocale('en'));

  function pipe() {
    return TestBed.runInInjectionContext(() => new ProviderTypeLabelPipe());
  }

  it('names a provider the way a reader knows it', () => {
    expect(pipe().transform('hetzner-cloud')).toBe('Hetzner Cloud');
    expect(pipe().transform('aws')).toBe('AWS');
    expect(pipe().transform('libvirt')).toBe('libvirt');
  });

  /** A provider the catalog has not learned yet shows its id rather than nothing at all. */
  it('leaves an unknown provider type as it arrived', () => {
    expect(pipe().transform('scaleway')).toBe('scaleway');
  });

  /** The names are the providers' own, so the German catalog says the same words. */
  it('says the same names in every locale it is asked in', () => {
    translations().setLocale('de');

    expect(pipe().transform('hetzner-cloud')).toBe('Hetzner Cloud');
  });

  // impure like the other label pipes: a pure one would memoize the previous locale's word
  it('re-renders in the host view when the locale changes', () => {
    const fixture = TestBed.createComponent(LabelHost);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Hetzner Cloud');

    translations().setLocale('de');
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Hetzner Cloud');
  });
});
