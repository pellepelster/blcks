import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { SettingsPanel } from './settings-panel';

describe('SettingsPanel', () => {
  const module = {
    id: 'test',
    path: 'group/test',
    name: 'Test',
    description: 'A test.',
    enabled: { name: 'enabled', label: 'On', description: 'Help', type: 'switch', default: false },
    settings: [
      {
        name: 'key',
        label: 'Key',
        description: 'Help',
        type: 'text',
        default: '',
        max_length: 9,
        secret: true,
      },
      {
        name: 'size',
        label: 'Size',
        description: 'Help',
        type: 'choice',
        default: 'a',
        choices: [
          { value: 'a', label: 'Small' },
          { value: 'b', label: 'Large' },
        ],
      },
    ],
  };
  const other = { ...module, id: 'other', path: 'other', description: 'Another one.' };
  const url = '/v1/group/test/admin/configuration';

  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  async function openSettings(enabled = true) {
    const fixture = TestBed.createComponent(SettingsPanel);
    fixture.componentRef.setInput('module', 'test');
    const element = fixture.nativeElement as HTMLElement;
    const update = async (action: () => void) => {
      action();
      await fixture.whenStable();
    };
    await update(() => http.expectOne('/v1/admin/configuration').flush([module, other]));
    const values = { values: { enabled, size: 'a' }, secrets: { key: true } };
    await update(() => http.expectOne(url).flush(values));
    const field = <T extends HTMLElement>(name: string) =>
      element.querySelector<T>(`#blcks-setting-test-${name}`)!;
    const save = () => element.querySelector<HTMLButtonElement>('form [type=submit]')!;
    const enter = (name: string, value: string, event: string) =>
      update(() => {
        field<HTMLInputElement>(name).value = value;
        field(name).dispatchEvent(new Event(event));
      });
    return { element, field, fixture, save, enter, update };
  }

  it('shows a form for the description of a module, and saves only the changes', async () => {
    const { element, enter, field, save, update } = await openSettings();
    expect(element.textContent).toContain('A test.');
    expect(field<HTMLInputElement>('key').type).toBe('password');
    expect(field<HTMLInputElement>('key').placeholder).toBe('Set, but never shown');
    expect(save().disabled).toBe(true);

    await enter('size', 'b', 'change');
    await enter('size', 'a', 'change');
    expect(save().disabled).toBe(true);
    await update(() => field('enabled').click());
    await enter('key', 'k', 'input');
    await update(() => save().click());
    const request = http.expectOne(url);
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ values: { enabled: false, key: 'k' } });
    const stored = { values: { enabled: true, size: 'a' }, secrets: { key: true } };
    await update(() => request.flush(stored));
    expect(element.querySelector('[role=status]')?.textContent).toBe('Saved');
    expect(field<HTMLInputElement>('key').value).toBe('');
    expect(field<HTMLInputElement>('enabled').checked).toBe(true);
    expect(save().disabled).toBe(true);
  });

  it('shows all problems, and keeps the changes', async () => {
    const { element, enter, field, save, update } = await openSettings();
    await enter('size', 'b', 'change');
    await update(() => save().click());
    const error = { status: 400, statusText: 'Bad Request' };
    const severity = 'error';
    const errors = [
      { code: 'test.key', severity, message: 'The key is wrong.', field: 'key' },
      { code: 'test.again', severity, message: 'Try again.' },
    ];
    await update(() => http.expectOne(url).flush({ errors }, error));
    const alerts = () => [...element.querySelectorAll('[role=alert]')];
    const problems = () => alerts().map((alert) => alert.textContent.trim());
    expect(problems()).toEqual(['The key is wrong.', 'Try again.']);
    expect(field('key').getAttribute('aria-describedby')).toContain(alerts()[0].id);
    expect(field('key').getAttribute('aria-invalid')).toBe('true');
    expect(field('size').getAttribute('aria-invalid')).toBeNull();
    expect(field<HTMLSelectElement>('size').value).toBe('b');

    await update(() => save().click());
    const conflict = { status: 409, statusText: 'Conflict' };
    const changed = [{ code: 'test.changed', severity, message: 'Others changed it.' }];
    await update(() => http.expectOne(url).flush({ errors: changed }, conflict));
    expect(problems()).toEqual(['Others changed it.']);
    expect(field<HTMLSelectElement>('size').value).toBe('b');
    expect(save().disabled).toBe(false);
  });

  it('shows warnings about what was saved', async () => {
    const { element, enter, field, save, update } = await openSettings();
    await enter('key', 'k', 'input');
    await update(() => save().click());
    const errors = [
      { code: 'test.short', severity: 'warning', message: 'The key is short.', field: 'key' },
    ];
    const stored = { values: { enabled: true, size: 'a' }, secrets: { key: true }, errors };
    await update(() => http.expectOne(url).flush(stored));
    expect(element.querySelector('[role=status]')!.textContent).toBe('Saved');
    expect(element.querySelector('.problem.warning')!.textContent).toContain('The key is short.');
    expect(field('key').getAttribute('aria-invalid')).toBeNull();
  });

  it('shows what was saved if this was only a part', async () => {
    const { element, enter, field, fixture, save, update } = await openSettings();
    await enter('size', 'b', 'change');
    await update(() => field('enabled').click());
    await update(() => save().click());
    const partly = { status: 504, statusText: 'Gateway Timeout' };
    const errors = [{ code: 'test.partly', severity: 'error', message: 'Only a part.' }];
    await update(() => http.expectOne(url).flush({ errors }, partly));
    const stored = { values: { enabled: false, size: 'a' }, secrets: { key: true } };
    await update(() => http.expectOne({ method: 'GET', url }).flush(stored));
    expect(fixture.componentInstance.enabled()).toBe(false);
    expect(element.querySelector('[role=alert]')!.textContent).toContain('Only a part.');
    // Can be tried again with all changes.
    expect(save().disabled).toBe(false);
    await update(() => save().click());
    const body = { values: { enabled: false, size: 'b' } };
    expect(http.expectOne(url).request.body).toEqual(body);
  });

  it('removes a secret only with the button', async () => {
    const { element, enter, save, update } = await openSettings();
    await enter('key', 'k', 'input');
    await enter('key', '', 'input');
    expect(save().disabled).toBe(true);
    const remove = element.querySelector<HTMLButtonElement>('[aria-label="Remove: Key"]')!;
    await update(() => remove.click());
    await update(() => save().click());
    expect(http.expectOne(url).request.body).toEqual({ values: { key: '' } });
  });

  it('module_7: shows only the settings of its module, if it has some', async () => {
    const { element, enter, field, fixture, save, update } = await openSettings();
    expect(element.querySelectorAll('form')).toHaveLength(1);
    expect(element.textContent).not.toContain('Another one.');
    await enter('size', 'b', 'change');

    await update(() => fixture.componentRef.setInput('module', 'other'));
    const values = { values: { enabled: true, size: 'a' }, secrets: { key: false } };
    await update(() => http.expectOne('/v1/other/admin/configuration').flush(values));
    expect(element.textContent).toContain('Another one.');
    expect(field('size')).toBeNull();
    // Changes that were not saved never get to another module.
    expect(save().disabled).toBe(true);

    await update(() => fixture.componentRef.setInput('module', 'third'));
    expect(element.textContent.trim()).toBe('');
    expect(fixture.componentInstance.hasContent()).toBe(false);
  });

  it('module_8: only shows the switch while the module is off', async () => {
    const { element, enter, field, fixture, save, update } = await openSettings(false);
    const fields = () => element.querySelectorAll('.setting').length;
    expect(fixture.componentInstance.enabled()).toBe(false);
    expect(element.textContent).toContain('A test.');
    expect(fields()).toBe(1);
    expect(save()).toBeNull();

    // The others are possibly needed to turn it on.
    await update(() => field('enabled').click());
    expect(fields()).toBe(3);
    await enter('key', 'k', 'input');
    await update(() => field('enabled').click());
    expect(fields()).toBe(1);
    expect(save()).toBeNull();
    await update(() => field('enabled').click());
    expect(field<HTMLInputElement>('key').value).toBe('');
    await update(() => save().click());
    const request = http.expectOne(url);
    expect(request.request.body).toEqual({ values: { enabled: true } });
    const stored = { values: { enabled: true, size: 'a' }, secrets: { key: true } };
    await update(() => request.flush(stored));
    expect(fixture.componentInstance.enabled()).toBe(true);
    expect(fields()).toBe(3);
  });
});
