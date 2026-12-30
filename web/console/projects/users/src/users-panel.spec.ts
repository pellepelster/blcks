import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { UsersPanel } from './users-panel';

describe('UsersPanel', () => {
  const url = '/v1/users/admin/accounts';
  const user = (id: string, email: string, name: string | null = null) => ({
    id,
    email,
    name,
    added: '2026-01-31T12:00:00Z',
  });
  const ada = user('u1', 'ada@example.org', 'Ada');
  const zoe = user('u2', 'zoe@example.org');

  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  const errors = (message: string, field?: string) => ({
    errors: [{ code: 'test.code', severity: 'error', message, field }],
  });

  async function open() {
    const fixture = TestBed.createComponent(UsersPanel);
    const element = fixture.nativeElement as HTMLElement;
    const update = async (action: () => void) => {
      action();
      await fixture.whenStable();
    };
    await update(() => {});
    const button = (label: string) =>
      [...element.querySelectorAll('button')].find(
        (button) => (button.getAttribute('aria-label') ?? button.textContent.trim()) === label,
      );
    const click = (label: string) => update(() => button(label)!.click());
    const rows = () =>
      [...element.querySelectorAll('tbody tr')].map((row) =>
        [...row.querySelectorAll('td')].slice(0, 2).map((cell) => cell.textContent.trim()),
      );
    const problem = () => element.querySelector('[role=alert]')?.textContent.trim();
    const fields = () => [...element.querySelectorAll('input')];
    const add = async (email: string, name: string) => {
      fields()[0].value = email;
      fields()[1].value = name;
      await click('Add');
    };
    return { add, button, click, element, fields, problem, rows, update };
  }

  it('shows the users, and adds one at the right place', async () => {
    const { add, element, fields, rows, update } = await open();
    await update(() => http.expectOne(url).flush([zoe]));
    expect(rows()).toEqual([['zoe@example.org', '']]);
    const day = new Date(zoe.added).toLocaleDateString();
    expect(element.querySelector('tbody')!.textContent).toContain(day);

    await add('Ada@example.org', 'Ada');
    const request = http.expectOne({ method: 'POST', url });
    expect(request.request.body).toEqual({ email: 'Ada@example.org', name: 'Ada' });
    await update(() => request.flush(ada));
    // Without loading them again, because the node possibly does not know the new one yet.
    http.verify();
    expect(rows()).toEqual([
      ['ada@example.org', 'Ada'],
      ['zoe@example.org', ''],
    ]);
    expect(fields().map((field) => field.value)).toEqual(['', '']);
  });

  it('tells why a user was not added, and keeps the input', async () => {
    const { add, element, fields, problem, rows, update } = await open();
    await update(() => http.expectOne(url).flush([]));
    expect(element.textContent).toContain('There are no users yet.');
    await add('ada', 'Ada');
    const invalid = { status: 400, statusText: 'Bad Request' };
    const answer = errors('The email address is not valid.', 'email');
    await update(() => http.expectOne(url).flush(answer, invalid));
    expect(problem()).toBe('The email address is not valid.');
    const described = fields().map((field) => field.getAttribute('aria-describedby'));
    expect(described).toEqual([element.querySelector('[role=alert]')!.id, null]);
    expect(fields().map((field) => field.value)).toEqual(['ada', 'Ada']);
    expect(rows()).toEqual([]);

    await add('ada@example.org', 'Ada');
    expect(problem()).toBeUndefined();
    const timeout = { status: 504, statusText: 'Gateway Timeout' };
    await update(() => http.expectOne(url).flush(errors('Not confirmed.'), timeout));
    expect(problem()).toBe('Not confirmed.');
  });

  it('deletes a user only after a confirmation', async () => {
    const { button, click, problem, rows, update } = await open();
    await update(() => http.expectOne(url).flush([ada, zoe]));
    await click('Delete: ada@example.org');
    http.verify();
    await click('Cancel');
    expect(button('Delete now: ada@example.org')).toBeUndefined();

    await click('Delete: ada@example.org');
    await click('Delete now: ada@example.org');
    const request = () => http.expectOne({ method: 'DELETE', url: `${url}/u1` });
    const unavailable = { status: 503, statusText: 'Service Unavailable' };
    await update(() => request().flush('', unavailable));
    expect(problem()).toContain('an unexpected error');
    expect(rows()).toHaveLength(2);
    await click('Delete now: ada@example.org');
    await update(() => request().flush(null));
    expect(rows()).toEqual([['zoe@example.org', '']]);
  });

  it('signs out a user', async () => {
    const { click, element, problem, rows, update } = await open();
    await update(() => http.expectOne(url).flush([ada, zoe]));
    const status = () => element.querySelector('[role=status]')!.textContent;
    const request = () => http.expectOne({ method: 'POST', url: `${url}/u2/sign-out` });
    await click('Sign out: zoe@example.org');
    await update(() => request().flush(null));
    expect(status()).toBe('zoe@example.org is signed out.');
    expect(rows()).toHaveLength(2);

    await click('Sign out: zoe@example.org');
    expect(status()).toBe('');
    const unknown = { status: 404, statusText: 'Not Found' };
    await update(() => request().flush(errors('There is no such user.'), unknown));
    expect(problem()).toBe('There is no such user.');
    expect(status()).toBe('');
  });

  it('can load the users again', async () => {
    const { click, element, problem, rows, update } = await open();
    await update(() => http.expectOne(url).error(new ProgressEvent('error')));
    expect(problem()).toBe('This node does not answer.');
    expect(element.textContent).not.toContain('There are no users yet.');
    await click('Try again');
    await update(() => http.expectOne(url).flush([ada]));
    expect(rows()).toHaveLength(1);
    expect(problem()).toBeUndefined();
  });
});
