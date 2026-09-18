import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { routes } from '../blcks.routes';
import { Translations } from '../i18n';

describe('NotFound', () => {
  beforeEach(async () => {
    TestBed.configureTestingModule({ providers: [provideRouter(routes)] });
    await TestBed.inject(Translations).setLocale('en');
  });

  it('is what a URL that matches no route shows', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/does-not-exist');

    const element = harness.routeNativeElement as HTMLElement;
    expect(element.textContent).toContain('Page not found');
    expect(element.querySelector('a[href="/"]')).not.toBeNull();
  });

  it('also catches an unknown service type', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/services/unknown-type');

    expect((harness.routeNativeElement as HTMLElement).textContent).toContain('Page not found');
  });
});
