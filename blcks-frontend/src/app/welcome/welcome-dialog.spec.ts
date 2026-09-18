import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { signal } from '@angular/core';
import { vi } from 'vitest';

import { Auth } from '../auth/auth';
import { type Locale, Translations } from '../i18n';
import { WelcomeDialog } from './welcome-dialog';
import {
  dismissWelcome,
  isWelcomeClosedForLogin,
  isWelcomeDismissed,
  WELCOME_CLOSED_KEY,
  WELCOME_COOKIE,
} from './welcome-state';

describe('WelcomeDialog', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    document.cookie = `${WELCOME_COOKIE}=; Path=/; Max-Age=0`;
    sessionStorage.removeItem(WELCOME_CLOSED_KEY);
    localStorage.removeItem(WELCOME_CLOSED_KEY);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: Auth, useValue: { authTime: signal(1000) } },
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpTesting.verify());

  async function create(locale: Locale = 'en') {
    await TestBed.inject(Translations).setLocale(locale);
    const fixture = TestBed.createComponent(WelcomeDialog);
    // Not whenStable: the open request is a pending task, so that would wait for the answer
    // the test has not given yet. tick() runs the effects that send the request.
    fixture.detectChanges();
    TestBed.tick();
    return fixture;
  }

  /** Answers [url] with [body], or with a 404 for null. Does not wait, see {@link answer}. */
  function flush(url: string, body: string | null) {
    const request = httpTesting.expectOne(url);
    if (body === null) {
      request.flush('', { status: 404, statusText: 'Not Found' });
    } else {
      request.flush(body);
    }
  }

  /** Answers the last request of a load and waits until the dialog shows the result. */
  async function answer(
    fixture: Awaited<ReturnType<typeof create>>,
    url: string,
    body: string | null,
  ) {
    flush(url, body);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function element(fixture: Awaited<ReturnType<typeof create>>): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the text of the active locale with its heading as the title', async () => {
    const fixture = await create('de');
    await answer(fixture, '/content/welcome/welcome.de.md', '# Willkommen\n\n**Hallo**');

    expect(element(fixture).querySelector('.modal-title')?.textContent).toBe('Willkommen');
    expect(element(fixture).querySelector('.markdown-body strong')?.textContent).toBe('Hallo');
  });

  it('falls back to English when the locale has no file', async () => {
    const fixture = await create('de');
    // the fallback request is sent at once, so the first answer must not wait for it
    flush('/content/welcome/welcome.de.md', null);
    await answer(fixture, '/content/welcome/welcome.en.md', '# Welcome');

    expect(element(fixture).querySelector('.modal-title')?.textContent).toBe('Welcome');
  });

  it('shows nothing when no file is there', async () => {
    const fixture = await create('en');
    await answer(fixture, '/content/welcome/welcome.en.md', null);

    expect(element(fixture).querySelector('.modal')).toBeNull();
  });

  it('uses the catalog title when the text has no heading', async () => {
    const fixture = await create('en');
    await answer(fixture, '/content/welcome/welcome.en.md', 'Just text.');

    expect(element(fixture).querySelector('.modal-title')?.textContent).toBe(
      'Welcome to Solidblocks',
    );
  });

  it('removes a script from the text', async () => {
    const fixture = await create('en');
    await answer(
      fixture,
      '/content/welcome/welcome.en.md',
      '# Hi\n\n<script>alert(1)</script>Text',
    );

    expect(element(fixture).querySelector('.markdown-body script')).toBeNull();
  });

  it('closes until the next login, without the cookie', async () => {
    const fixture = await create('en');
    await answer(fixture, '/content/welcome/welcome.en.md', '# Welcome');

    (element(fixture).querySelector('.modal-footer .btn-primary') as HTMLButtonElement).click();
    fixture.detectChanges();

    expect(element(fixture).querySelector('.modal')).toBeNull();
    expect(isWelcomeClosedForLogin(1000)).toBe(true);
    expect(isWelcomeClosedForLogin(2000)).toBe(false);
    expect(isWelcomeDismissed()).toBe(false);
  });

  it('stores the cookie on "do not show again"', async () => {
    const fixture = await create('en');
    await answer(fixture, '/content/welcome/welcome.en.md', '# Welcome');

    (element(fixture).querySelector('.modal-footer .btn-secondary') as HTMLButtonElement).click();
    fixture.detectChanges();

    expect(element(fixture).querySelector('.modal')).toBeNull();
    expect(isWelcomeDismissed()).toBe(true);
  });

  it('routes a link into the console and closes', async () => {
    const fixture = await create('en');
    await answer(fixture, '/content/welcome/welcome.en.md', '# Welcome\n\n[CLI](/cli)');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

    (element(fixture).querySelector('.markdown-body a') as HTMLAnchorElement).click();
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledWith('/cli');
    expect(element(fixture).querySelector('.modal')).toBeNull();
  });

  it('fetches nothing for a reader who dismissed it', async () => {
    dismissWelcome();
    const fixture = await create('en');

    httpTesting.expectNone('/content/welcome/welcome.en.md');
    expect(element(fixture).querySelector('.modal')).toBeNull();
  });

  it('fetches nothing when it was closed for this login', async () => {
    localStorage.setItem(WELCOME_CLOSED_KEY, '1000');
    const fixture = await create('en');

    httpTesting.expectNone('/content/welcome/welcome.en.md');
    expect(element(fixture).querySelector('.modal')).toBeNull();
  });
});
