import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { STORAGE_KEY } from './session/session';
import jsQR from 'jsqr';

import { App } from './app';
import { appConfig } from './app.config';

const CODE = '/v1/session/app/code';

/** What a phone reads from the picture on the page. */
function scan(element: HTMLElement): string | undefined {
  const svg = element.querySelector('svg.qr')!;
  const size = Number(svg.getAttribute('viewBox')!.split(' ')[2]);
  const scale = 4;
  const width = size * scale;
  const pixels = new Uint8ClampedArray(width * width * 4).fill(255);
  for (const [, x, y] of svg
    .querySelector('path')!
    .getAttribute('d')!
    .matchAll(/M(\d+) (\d+)/g)) {
    for (let dy = 0; dy < scale; dy++) {
      for (let dx = 0; dx < scale; dx++) {
        const pixel = (Number(y) * scale + dy) * width + Number(x) * scale + dx;
        pixels.fill(0, pixel * 4, pixel * 4 + 3);
      }
    }
  }
  return jsQR(pixels, width, width)?.data;
}

describe('App', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    sessionStorage.setItem(STORAGE_KEY, 'token');
    TestBed.configureTestingModule({
      providers: [...appConfig.providers, provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
    sessionStorage.clear();
  });

  async function open(session?: object) {
    const fixture = TestBed.createComponent(App);
    const element: HTMLElement = fixture.nativeElement;
    const settle = async () => {
      // The second round is for requests that start once the changes of the first one are rendered.
      for (let round = 0; round < 2; round++) {
        await vi.advanceTimersByTimeAsync(1);
        fixture.detectChanges();
      }
    };
    await settle();
    if (session) {
      const info = { name: 'ada+x@example.org', role: 'user', shared: false, ...session };
      http.expectOne('/v1/session').flush(info);
      await settle();
    }
    const button = (name: string) =>
      [...element.querySelectorAll('button')].find((button) => button.textContent.trim() === name);
    const click = async (name: string) => {
      button(name)!.click();
      await settle();
    };
    const wait = async (milliseconds: number) => {
      await vi.advanceTimersByTimeAsync(milliseconds);
      await settle();
    };
    const create = async () => {
      http
        .expectOne({ method: 'POST', url: CODE })
        .flush({ code: 'ab12'.repeat(16), expires_in_seconds: 120 });
      await settle();
    };
    return { element, button, click, wait, create, settle };
  }

  it('session_1: shows a code that an app can read, until it is used', async () => {
    const { element, button, click, wait, create } = await open({});
    expect(element.textContent).toContain('ada+x@example.org');
    // Not before somebody asks for it.
    expect(element.querySelector('svg')).toBeNull();
    await click('Show the code');
    await create();
    const link = `${location.origin}/apps/connect#token=${'ab12'.repeat(16)}&user=ada%2Bx%40example.org`;
    expect(scan(element)).toBe(link);
    expect(element.textContent).not.toContain('ab12');
    expect(element.textContent).toContain('Valid for 2:00');

    await wait(2_000);
    expect(element.textContent).toContain('Valid for 1:58');
    http.expectOne({ method: 'GET', url: CODE }).flush({ used: false });
    await wait(2_000);
    // The next attempt can work.
    http
      .expectOne({ method: 'GET', url: CODE })
      .flush(null, { status: 503, statusText: 'Unavailable' });
    await wait(2_000);
    http.expectOne({ method: 'GET', url: CODE }).flush({ used: true });
    await wait(0);
    expect(element.textContent).toContain('The app is connected.');
    expect(element.querySelector('svg')).toBeNull();
    // It does not ask anymore.
    await wait(10_000);
    expect(button('Show a new code')).toBeTruthy();
  });

  it('removes a code that has expired, and only shows a new one if asked', async () => {
    const { element, click, wait, create } = await open({});
    await click('Show the code');
    await create();
    for (let second = 0; second < 119; second++) {
      await wait(1_000);
      http.match(CODE).forEach((request) => request.flush({ used: false }));
    }
    expect(element.querySelector('svg')).toBeTruthy();
    await wait(1_000);
    expect(element.querySelector('svg')).toBeNull();
    expect(element.textContent).toContain('The code has expired.');
    http.match(CODE);
    await wait(10_000);
    await click('Show a new code');
    await create();
    expect(element.querySelector('svg')).toBeTruthy();
    await wait(0);
  });

  it('can try again if there is no code', async () => {
    const { element, click, settle } = await open({});
    await click('Show the code');
    http.expectOne(CODE).flush(null, { status: 503, statusText: 'Unavailable' });
    await settle();
    expect(element.querySelector('[role=alert]')?.textContent).toContain('try again');
    await click('Show a new code');
    http.expectOne(CODE).flush(null, { status: 403, statusText: 'Forbidden' });
    await settle();
    expect(element.querySelector('[role=alert]')?.textContent).toContain('cannot connect an app');
  });

  it('session_1: does not offer a code to the admin token', async () => {
    const { element, button } = await open({ name: 'admin', role: 'admin', shared: true });
    expect(element.textContent).toContain('The admin token cannot connect an app.');
    expect(button('Show the code')).toBeUndefined();
  });

  it('needs a login, and forgets the code on logout', async () => {
    const { element, click, create } = await open({});
    await click('Show the code');
    await create();
    await click('Log out');
    http.expectOne({ method: 'DELETE', url: '/v1/session' }).flush(null);
    http.expectOne('/v1/logins').flush([]);
    expect(sessionStorage.getItem(STORAGE_KEY)).toBeNull();
    expect(element.querySelector('blcks-login')).toBeTruthy();
    expect(element.querySelector('svg')).toBeNull();
  });
});
