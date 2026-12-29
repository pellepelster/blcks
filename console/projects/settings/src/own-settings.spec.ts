import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { OwnSettings } from './own-settings';

describe('OwnSettings', () => {
  const module = {
    id: 'test',
    path: 'group/test',
    name: 'Test',
    description: 'Only for you.',
    settings: [{ name: 'ai', label: 'AI', description: 'Help', type: 'switch', default: false }],
  };
  const url = '/v1/group/test/settings';
  const values = (ai: boolean) => ({ values: { ai }, secrets: {} });

  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  function open() {
    const fixture = TestBed.createComponent(OwnSettings);
    const element = fixture.nativeElement as HTMLElement;
    const update = async (action: () => void) => {
      action();
      await fixture.whenStable();
    };
    return { element, update };
  }

  it('shows the own settings of each module, and saves them', async () => {
    const { element, update } = open();
    await update(() => http.expectOne('/v1/settings').flush([module]));
    await update(() => http.expectOne(url).flush(values(false)));
    expect(element.querySelector('h2')!.textContent).toBe('Test');
    expect(element.textContent).toContain('Only for you.');
    const field = element.querySelector<HTMLInputElement>('[role=switch]')!;
    const save = element.querySelector<HTMLButtonElement>('[type=submit]')!;
    expect(field.checked).toBe(false);

    await update(() => field.click());
    await update(() => save.click());
    const request = http.expectOne({ method: 'PUT', url });
    expect(request.request.body).toEqual({ values: { ai: true } });
    await update(() => request.flush(values(true)));
    expect(element.querySelector('[role=status]')!.textContent).toBe('Saved');
    expect(field.checked).toBe(true);
    http.verify();
  });

  it('tells why nothing was saved', async () => {
    const { element, update } = open();
    await update(() => http.expectOne('/v1/settings').flush([module]));
    await update(() => http.expectOne(url).flush(values(false)));
    await update(() => element.querySelector<HTMLElement>('[role=switch]')!.click());
    for (const [status, answer, expected] of [
      [409, 'Test is turned off', 'An administrator turned this off.'],
      [409, 'changed', 'others changed these settings'],
      [403, 'Several people can use this token.', 'Several people can use this token.'],
    ] as const) {
      await update(() => element.querySelector<HTMLElement>('[type=submit]')!.click());
      const request = http.expectOne({ method: 'PUT', url });
      await update(() => request.flush(answer, { status, statusText: 'Error' }));
      expect(element.querySelector('[role=alert]')!.textContent).toContain(expected);
    }
  });

  it('tells if there are none, and can try again', async () => {
    const { element, update } = open();
    await update(() => http.expectOne('/v1/settings').error(new ProgressEvent('error')));
    expect(element.querySelector('[role=alert]')!.textContent).toContain('could not be loaded');
    expect(element.textContent).not.toContain('nothing to set');
    await update(() => element.querySelector<HTMLElement>('button')!.click());
    await update(() => http.expectOne('/v1/settings').flush([]));
    expect(element.querySelector('[role=alert]')).toBeNull();
    expect(element.textContent).toContain('There is nothing to set yet.');
  });
});
