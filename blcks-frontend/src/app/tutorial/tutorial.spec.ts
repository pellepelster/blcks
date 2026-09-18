import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { type Locale, Translations } from '../i18n';
import { Tutorial } from './tutorial';

describe('Tutorial', () => {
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
    const fixture = TestBed.createComponent(Tutorial);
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
    flush('/content/tutorial/wuphf.de.md', '# Tutorial\n\n## 1. service1 anlegen');
    await fixture.whenStable();
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('h1, h2')?.textContent).toContain('Tutorial');
    expect(element.querySelector('.markdown-body h2')?.textContent).toBe('1. service1 anlegen');
  });

  it('falls back to English', async () => {
    const fixture = await create('de');
    flush('/content/tutorial/wuphf.de.md', null);
    flush('/content/tutorial/wuphf.en.md', '# Tutorial\n\n## 1. Create service1');
    await fixture.whenStable();
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.markdown-body h2')?.textContent,
    ).toBe('1. Create service1');
  });

  it('says so when no file is there', async () => {
    const fixture = await create('en');
    flush('/content/tutorial/wuphf.en.md', null);
    await fixture.whenStable();
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Could not load the tutorial.',
    );
  });
});
