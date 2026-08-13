import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { HealthLabelPipe, StatusLabelPipe } from './status-label.pipe';
import { Translations } from '../../i18n';

@Component({
  imports: [StatusLabelPipe, HealthLabelPipe],
  template: `<span>{{ 'error' | statusLabel }}</span
    ><em>{{ 'unhealthy' | healthLabel }}</em>`,
})
class LabelHost {}

describe('StatusLabelPipe / HealthLabelPipe', () => {
  function translations() {
    return TestBed.inject(Translations);
  }

  afterEach(() => translations().setLocale('en'));

  it('leaves the English values as the server sent them', () => {
    const pipe = TestBed.runInInjectionContext(() => new StatusLabelPipe());
    expect(pipe.transform('working')).toBe('working');
  });

  it('translates the status values', () => {
    translations().setLocale('de');
    const pipe = TestBed.runInInjectionContext(() => new StatusLabelPipe());
    expect(pipe.transform('working')).toBe('in Arbeit');
    expect(pipe.transform('pending')).toBe('ausstehend');
  });

  it('phrases health as availability, matching the column heading', () => {
    translations().setLocale('de');
    const pipe = TestBed.runInInjectionContext(() => new HealthLabelPipe());
    expect(pipe.transform('healthy')).toBe('verfügbar');
    expect(pipe.transform('unhealthy')).toBe('nicht verfügbar');
  });

  it('falls through to the raw value for a status the catalog does not know', () => {
    translations().setLocale('de');
    const pipe = TestBed.runInInjectionContext(() => new StatusLabelPipe());
    expect(pipe.transform('something-new')).toBe('something-new');
  });

  // Why the pipes are impure: a pure pipe memoizes on its argument, so a value that
  // does not change across a locale switch would keep its previous translation.
  it('re-renders a value that did not change when the locale does', async () => {
    const fixture = TestBed.createComponent(LabelHost);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('span')?.textContent).toBe('error');
    expect(el.querySelector('em')?.textContent).toBe('unhealthy');

    translations().setLocale('de');
    await fixture.whenStable();

    expect(el.querySelector('span')?.textContent).toBe('Fehler');
    expect(el.querySelector('em')?.textContent).toBe('nicht verfügbar');
  });
});
