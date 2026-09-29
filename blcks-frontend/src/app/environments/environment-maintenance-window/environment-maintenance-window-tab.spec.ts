import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';

import { EnvironmentMaintenanceWindowResponse, MaintenanceWindowResponse } from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentMaintenanceWindowTab } from './environment-maintenance-window-tab';

const LIMITS = { minMinutes: 60, maxMinutes: 480, stepMinutes: 15 };

/** Reading, setting and removing the maintenance window of an environment. */
describe('EnvironmentMaintenanceWindowTab', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EnvironmentMaintenanceWindowTab],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'env1' }), data: {} } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    TestBed.inject(Translations).setLocale('en');
  });

  const URL = '/environments/env1/maintenance-window';

  function answer(window: MaintenanceWindowResponse | null): EnvironmentMaintenanceWindowResponse {
    return {
      window: window ?? undefined,
      limits: LIMITS,
      next: window ? { start: '2026-10-03T22:00:00Z', end: '2026-10-04T02:00:00Z' } : undefined,
    };
  }

  function create(window: MaintenanceWindowResponse | null) {
    const fixture = TestBed.createComponent(EnvironmentMaintenanceWindowTab);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith(URL))
      .flush(answer(window));
    fixture.detectChanges();
    return fixture;
  }

  function element(fixture: { nativeElement: unknown }): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function click(fixture: { nativeElement: unknown; detectChanges: () => void }, selector: string) {
    element(fixture).querySelector<HTMLElement>(selector)!.click();
    fixture.detectChanges();
  }

  const saturdayNight: MaintenanceWindowResponse = {
    recurrence: 'weekly',
    days: ['SATURDAY', 'SUNDAY'],
    start: '22:00',
    end: '02:00',
  };

  it('says when the environment has no window', () => {
    const fixture = create(null);

    expect(element(fixture).querySelector('[data-maintenance-window-none]')).not.toBeNull();
    expect(element(fixture).querySelector('[data-maintenance-window-remove]')).toBeNull();
    expect(element(fixture).querySelector('[data-maintenance-window-edit]')!.textContent).toContain(
      'Set window',
    );
  });

  it('describes a weekly window in one sentence', () => {
    const fixture = create(saturdayNight);

    expect(
      element(fixture).querySelector('[data-maintenance-window-schedule]')!.textContent,
    ).toContain('Every Saturday and Sunday, 22:00 – 02:00 UTC');
    expect(element(fixture).textContent).toContain('ends on the day after it starts');
    expect(element(fixture).querySelector('[data-maintenance-window-next]')).not.toBeNull();
  });

  it('describes a monthly window', () => {
    const fixture = create({
      recurrence: 'monthly',
      week: 'LAST',
      day: 'SUNDAY',
      start: '01:00',
      end: '03:00',
    });

    expect(
      element(fixture).querySelector('[data-maintenance-window-schedule]')!.textContent,
    ).toContain('On the last Sunday of every month, 01:00 – 03:00 UTC');
  });

  it('sets a new window from the defaults', () => {
    const fixture = create(null);
    click(fixture, '[data-maintenance-window-edit]');
    click(fixture, 'button[type=submit]');

    const request = httpTesting.expectOne((req) => req.method === 'PUT' && req.url.endsWith(URL));
    expect(request.request.body).toEqual({
      recurrence: 'weekly',
      days: ['SUNDAY'],
      week: undefined,
      day: undefined,
      start: '02:00',
      end: '04:00',
    });
    request.flush(answer({ recurrence: 'weekly', days: ['SUNDAY'], start: '02:00', end: '04:00' }));
    fixture.detectChanges();

    expect(element(fixture).querySelector('form')).toBeNull();
    expect(
      element(fixture).querySelector('[data-maintenance-window-schedule]')!.textContent,
    ).toContain('Every Sunday');
  });

  // the length is what the limits are about, so moving the start keeps it
  it('moves the end with the start', () => {
    const fixture = create(saturdayNight);
    click(fixture, '[data-maintenance-window-edit]');

    const start = element(fixture).querySelector<HTMLInputElement>('[data-time-window-start]')!;
    start.value = '23:00';
    start.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(element(fixture).querySelector<HTMLInputElement>('[data-time-window-end]')!.value).toBe(
      '03:00',
    );
    expect(element(fixture).querySelector('[data-time-window-summary]')!.textContent).toContain(
      '23:00 – 03:00 UTC · 4 h · ends the next day',
    );
  });

  it('does not send a window without a day', () => {
    const fixture = create({
      recurrence: 'weekly',
      days: ['SUNDAY'],
      start: '02:00',
      end: '04:00',
    });
    click(fixture, '[data-maintenance-window-edit]');
    click(fixture, '[data-recurrence-day=SUNDAY]');
    click(fixture, 'button[type=submit]');

    httpTesting.expectNone((req) => req.method === 'PUT');
    expect(element(fixture).textContent).toContain('Select at least one day.');
  });

  it('shows what the backend refused and stays in the form', () => {
    const fixture = create(null);
    click(fixture, '[data-maintenance-window-edit]');
    click(fixture, 'button[type=submit]');

    httpTesting
      .expectOne((req) => req.method === 'PUT')
      .flush(
        { errors: [{ code: 'REJECTED', field: '', message: 'the environment is deleted' }] },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect(element(fixture).querySelector('form')).not.toBeNull();
    expect(element(fixture).textContent).toContain('the environment is deleted');
  });

  it('removes the window', () => {
    const fixture = create(saturdayNight);
    click(fixture, '[data-maintenance-window-remove]');

    httpTesting
      .expectOne((req) => req.method === 'DELETE' && req.url.endsWith(URL))
      .flush(null, { status: 204, statusText: 'No Content' });
    fixture.detectChanges();

    expect(element(fixture).querySelector('[data-maintenance-window-none]')).not.toBeNull();
  });
});
