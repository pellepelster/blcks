import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { type Locale, Translations } from '../i18n';
import { Imprint } from './imprint';

describe('Imprint', () => {
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpTesting.verify());

  async function create(locale: Locale) {
    await TestBed.inject(Translations).setLocale(locale);
    const fixture = TestBed.createComponent(Imprint);
    fixture.detectChanges();
    TestBed.tick();
    return fixture;
  }

  function flush(url: string, body: string | null) {
    const request = httpTesting.expectOne(url);
    if (body === null) {
      request.flush('', { status: 404, statusText: 'Not Found' });
    } else {
      request.flush(body);
    }
  }

  it('shows the text of the active locale with its heading as the page title', async () => {
    const fixture = await create('de');
    flush('/content/legal/imprint.de.md', '# Impressum\n\n## Anbieter');
    await fixture.whenStable();
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('h1, h2')?.textContent).toContain('Impressum');
    expect(element.querySelector('.markdown-body h2')?.textContent).toBe('Anbieter');
  });

  it('falls back to English', async () => {
    const fixture = await create('de');
    flush('/content/legal/imprint.de.md', null);
    flush('/content/legal/imprint.en.md', '# Imprint\n\n## Provider');
    await fixture.whenStable();
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.markdown-body h2')?.textContent,
    ).toBe('Provider');
  });

  it('says so when no file is there', async () => {
    const fixture = await create('en');
    flush('/content/legal/imprint.en.md', null);
    await fixture.whenStable();
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Could not load the imprint.',
    );
  });
});
