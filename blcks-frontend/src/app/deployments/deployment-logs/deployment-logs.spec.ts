import { TestBed } from '@angular/core/testing';
import { Observable, Subject, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { DeploymentLogs, LogSource } from './deployment-logs';
import {
  DeploymentLogLineResponse,
  DeploymentLogPageResponse,
  DeploymentResponse,
  DeploymentsControllerService,
} from '../../api';
import { pageOf } from '../../shared/testing/paged';

describe('DeploymentLogs', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  function configure(
    response: (...args: unknown[]) => Observable<DeploymentLogPageResponse>,
    deployments: Partial<DeploymentResponse>[] = [],
  ) {
    const listDeploymentLogs = vi.fn(response);
    TestBed.configureTestingModule({
      imports: [DeploymentLogs],
      providers: [
        {
          provide: DeploymentsControllerService,
          useValue: {
            listDeploymentLogs,
            listDeployments: () => of(pageOf(deployments)),
          },
        },
      ],
    });
    return listDeploymentLogs;
  }

  const deployment = (id: string, environment: string) => ({
    id,
    service: {
      id: 'svc-1',
      name: 'db',
      type: 'postgresql-standalone',
      capabilities: {
        requiresServer: false,
        supportsTakeout: true,
        supportsHealthCheck: false,
        supportsSecretRotation: false,
      },
    },
    environment: { id: `env-${environment}`, name: environment, tenant: 'tenant-1' },
  });

  function create(source: LogSource = { kind: 'deployment', deploymentId: 'dep-1' }) {
    const fixture = TestBed.createComponent(DeploymentLogs);
    fixture.componentRef.setInput('source', source);
    fixture.detectChanges();
    return fixture;
  }

  const line = (
    time: string,
    message: string,
    level: DeploymentLogLineResponse.LevelEnum = 'info',
    version = 3,
  ) => ({
    time,
    message,
    level,
    server: 'srv000000001',
    version,
  });

  const page = (
    items: DeploymentLogPageResponse['items'],
    total = items.length,
  ): DeploymentLogPageResponse => ({
    items,
    total,
    page: 0,
    pageSize: 100,
    windowStart: '2026-08-18T10:00:00Z',
    windowEnd: '2026-08-25T10:00:00Z',
  });

  it('loads the first page of the last seven days, newest first', () => {
    const spy = configure(() =>
      of(
        page([
          line('2026-08-25T09:00:05Z', 'Started'),
          line('2026-08-25T09:00:00Z', 'Booting', 'error'),
        ]),
      ),
    );

    const el = create().nativeElement as HTMLElement;

    expect(spy).toHaveBeenCalledWith('dep-1', 0, 100, undefined, undefined, undefined, true);
    const rows = el.querySelectorAll('tbody tr');
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('Started');
    expect(rows[0].textContent).toContain('info');
    // each level carries the theme's class for it, error being the one a reader looks for
    expect(rows[1].querySelectorAll('td')[2].classList).toContain('log-level-error');
  });

  it("shows the configuration version each line's deployment rolled out", () => {
    configure(() =>
      of(
        page([
          line('2026-08-25T09:00:05Z', 'Started', 'info', 4),
          { ...line('2026-08-25T09:00:00Z', 'Booting'), version: undefined },
        ]),
      ),
    );

    const rows = (create().nativeElement as HTMLElement).querySelectorAll('tbody tr');

    expect(rows[0].querySelectorAll('td')[1].textContent?.trim()).toBe('4');
    // a record naming a deployment that is gone; the backend leaves the field off
    expect(rows[1].querySelectorAll('td')[1].textContent?.trim()).toBe('-');
  });

  it('renders a line no level could be found for as a dash', () => {
    // the backend leaves the field off the line rather than guessing
    configure(() => of(page([{ ...line('2026-08-25T09:00:05Z', 'Started'), level: undefined }])));

    const el = create().nativeElement as HTMLElement;

    const cell = el.querySelectorAll('tbody tr td')[2];
    expect(cell.textContent?.trim()).toBe('-');
    expect(cell.className).not.toContain('log-level-');
  });

  it('pages through the window the first page froze', () => {
    const spy = configure(() => of(page([line('2026-08-25T09:00:00Z', 'x')], 250)));
    const fixture = create();
    const el = fixture.nativeElement as HTMLElement;

    Array.from(el.querySelectorAll<HTMLButtonElement>('.page-link'))
      .find((b) => b.textContent?.trim() === 'Next')
      ?.click();
    fixture.detectChanges();

    // the end the backend answered with, handed back so page 2 is page 2 of the same window
    expect(spy).toHaveBeenLastCalledWith(
      'dep-1',
      1,
      100,
      undefined,
      '2026-08-25T10:00:00Z',
      undefined,
      true,
    );
  });

  // the toolbar stays live while a page is on its way, so a reader can refresh out of a page
  // read; what the refresh asked for must be what ends up on screen
  it('shows what was asked for last, not the answer that arrives last', () => {
    const answers: Subject<DeploymentLogPageResponse>[] = [];
    configure(() => {
      const answer = new Subject<DeploymentLogPageResponse>();
      answers.push(answer);
      return answer;
    });
    const fixture = create();
    const el = fixture.nativeElement as HTMLElement;

    answers[0].next(page([line('2026-08-25T09:00:00Z', 'page one')], 250));
    fixture.detectChanges();

    Array.from(el.querySelectorAll<HTMLButtonElement>('.page-link'))
      .find((b) => b.textContent?.trim() === 'Next')!
      .click();
    fixture.detectChanges();

    // page 2 is still on its way when the reader asks for a fresh first page
    Array.from(el.querySelectorAll('button'))
      .find((b) => b.textContent?.includes('Refresh'))!
      .click();
    fixture.detectChanges();

    answers[2].next(page([line('2026-08-25T09:00:03Z', 'fresh page one')], 250));
    answers[1].next(page([line('2026-08-25T09:00:01Z', 'page two')], 250));
    fixture.detectChanges();

    expect(el.textContent).toContain('fresh page one');
    expect(el.textContent).not.toContain('page two');
  });

  // the fresh page already carries what the tick was about to prepend, so landing it late
  // would show those lines twice
  it('drops a live answer that a refresh has overtaken', () => {
    const answers: Subject<DeploymentLogPageResponse>[] = [];
    configure(() => {
      const answer = new Subject<DeploymentLogPageResponse>();
      answers.push(answer);
      return answer;
    });
    const fixture = create();
    const el = fixture.nativeElement as HTMLElement;

    answers[0].next(page([line('2026-08-25T09:00:05Z', 'Started')]));
    fixture.detectChanges();

    const live = el.querySelector('#deployment-logs-live') as HTMLInputElement;
    live.checked = true;
    live.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    // a tick goes out, and the reader hits refresh before it comes back
    vi.advanceTimersByTime(3000);
    fixture.detectChanges();
    Array.from(el.querySelectorAll('button'))
      .find((b) => b.textContent?.includes('Refresh'))!
      .click();
    fixture.detectChanges();

    // the fresh window already contains the line the tick was carrying
    answers[2].next(
      page([line('2026-08-25T09:00:09Z', 'Serving'), line('2026-08-25T09:00:05Z', 'Started')]),
    );
    answers[1].next(page([line('2026-08-25T09:00:09Z', 'Serving')]));
    fixture.detectChanges();

    const messages = Array.from(el.querySelectorAll('tbody tr')).map((row) => row.textContent);
    expect(messages.filter((text) => text?.includes('Serving'))).toHaveLength(1);
    expect(messages).toHaveLength(2);
  });

  it('applies a search after the typing pauses, from the first page of a new window', () => {
    const spy = configure(() => of(page([line('2026-08-25T09:00:00Z', 'x')], 250)));
    const fixture = create();
    const el = fixture.nativeElement as HTMLElement;

    const input = el.querySelector('input[type="search"]') as HTMLInputElement;
    input.value = 'error';
    input.dispatchEvent(new Event('input'));
    vi.advanceTimersByTime(100);
    expect(spy).toHaveBeenCalledTimes(1);

    vi.advanceTimersByTime(300);
    fixture.detectChanges();
    expect(spy).toHaveBeenCalledTimes(2);
    expect(spy).toHaveBeenLastCalledWith('dep-1', 0, 100, 'error', undefined, undefined, true);
  });

  it('live mode asks for what came after the newest line and puts it on top', () => {
    let calls = 0;
    const spy = configure(() =>
      of(
        calls++ === 0
          ? page([line('2026-08-25T09:00:05Z', 'Started')])
          : page([line('2026-08-25T09:00:09Z', 'Serving')]),
      ),
    );
    const fixture = create();
    const el = fixture.nativeElement as HTMLElement;

    const live = el.querySelector('#deployment-logs-live') as HTMLInputElement;
    live.checked = true;
    live.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    vi.advanceTimersByTime(3000);
    fixture.detectChanges();

    expect(spy).toHaveBeenLastCalledWith(
      'dep-1',
      undefined,
      100,
      undefined,
      undefined,
      '2026-08-25T09:00:05Z',
      true,
    );
    const rows = el.querySelectorAll('tbody tr');
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('Serving');
    // no page numbers while following along
    expect(el.querySelector('.pagination')).toBeNull();
  });

  it('does not follow along while not on the first page', () => {
    const spy = configure(() => of(page([line('2026-08-25T09:00:00Z', 'x')], 250)));
    const fixture = create();
    const el = fixture.nativeElement as HTMLElement;

    const live = el.querySelector('#deployment-logs-live') as HTMLInputElement;
    live.checked = true;
    live.dispatchEvent(new Event('change'));
    Array.from(el.querySelectorAll<HTMLButtonElement>('.page-link'))
      .find((b) => b.textContent?.trim() === 'Next')
      ?.click();
    fixture.detectChanges();
    const callsAfterPaging = spy.mock.calls.length;

    vi.advanceTimersByTime(6000);

    expect(spy).toHaveBeenCalledTimes(callsAfterPaging);
  });

  it('a deployment source reads it without offering an environment to choose', () => {
    const spy = configure(() => of(page([line('2026-08-25T09:00:00Z', 'x')])));

    const el = create().nativeElement as HTMLElement;

    // the deployment runs in exactly one environment, and its page already says which
    expect(el.querySelector('blcks-environment-picker')).toBeNull();
    expect(spy).toHaveBeenCalledWith('dep-1', 0, 100, undefined, undefined, undefined, true);
  });

  it('a service source reads the first environment and offers the others', () => {
    const spy = configure(
      () => of(page([line('2026-08-25T09:00:00Z', 'x')])),
      // The read asks for this service's active rollouts, so a superseded one never arrives; the
      // backend leaves it out rather than the picker.
      [deployment('dep-prod', 'production'), deployment('dep-def', 'default')],
    );

    const el = create({ kind: 'service', serviceId: 'svc-1' }).nativeElement as HTMLElement;

    // by environment name, whatever order they came back in
    const options = Array.from(el.querySelectorAll('option')).map((o) => o.textContent?.trim());
    expect(options).toEqual(['default', 'production']);
    // a service page reads every rollout in the environment, not just the newest one
    expect(spy).toHaveBeenCalledWith('dep-def', 0, 100, undefined, undefined, undefined, false);
  });

  // the reader named a service and an environment, not one of its rollouts
  it('a service source offers no records switch and reads every rollout', () => {
    const spy = configure(
      () => of(page([line('2026-08-25T09:00:00Z', 'x')])),
      [deployment('dep-def', 'default')],
    );

    const el = create({ kind: 'service', serviceId: 'svc-1' }).nativeElement as HTMLElement;

    expect(el.querySelector('#deployment-logs-deployment-only')).toBeNull();
    expect(el.querySelector('blcks-environment-picker')).not.toBeNull();
    expect(spy).toHaveBeenCalledWith('dep-def', 0, 100, undefined, undefined, undefined, false);
  });

  it('a deployment source offers the records switch and widens the read when it is off', () => {
    const spy = configure(() => of(page([line('2026-08-25T09:00:00Z', 'x')])));

    const fixture = create();
    const el = fixture.nativeElement as HTMLElement;
    const toggle = el.querySelector('#deployment-logs-deployment-only') as HTMLInputElement;
    expect(toggle.checked).toBe(true);

    toggle.checked = false;
    toggle.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    // a different set of records, so the frozen window starts over
    expect(spy).toHaveBeenLastCalledWith('dep-1', 0, 100, undefined, undefined, undefined, false);
  });

  it('picking another environment keeps the search and starts a new window', () => {
    const spy = configure(
      () => of(page([line('2026-08-25T09:00:00Z', 'x')], 250)),
      [deployment('dep-def', 'default'), deployment('dep-prod', 'production')],
    );
    const fixture = create({ kind: 'service', serviceId: 'svc-1' });
    const el = fixture.nativeElement as HTMLElement;

    const search = el.querySelector('input[type="search"]') as HTMLInputElement;
    search.value = 'error';
    search.dispatchEvent(new Event('input'));
    vi.advanceTimersByTime(300);
    fixture.detectChanges();

    const select = el.querySelector('select') as HTMLSelectElement;
    select.value = 'env-production';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    // another machine's journal, same reader with the same question: no frozen window, page one
    expect(spy).toHaveBeenLastCalledWith('dep-prod', 0, 100, 'error', undefined, undefined, false);
  });

  it('a service that is not deployed says so instead of showing an empty log', () => {
    const spy = configure(() => of(page([])), []);

    const el = create({ kind: 'service', serviceId: 'svc-1' }).nativeElement as HTMLElement;

    expect(el.textContent).toContain('Not deployed anywhere yet');
    expect(el.querySelector('input[type="search"]')).toBeNull();
    expect(spy).not.toHaveBeenCalled();
  });

  it('shows an error when the request fails', () => {
    configure(() => throwError(() => new Error('boom')));

    const el = create().nativeElement as HTMLElement;

    expect(el.querySelector('.alert-danger')?.textContent).toContain('Could not load the logs');
  });
});
