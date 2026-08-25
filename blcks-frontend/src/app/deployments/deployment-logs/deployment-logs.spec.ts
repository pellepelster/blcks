import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { DeploymentLogs } from './deployment-logs';
import { DeploymentLogPageResponse, DeploymentsControllerService } from '../../api';

describe('DeploymentLogs', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  function configure(response: (...args: unknown[]) => Observable<DeploymentLogPageResponse>) {
    const getDeploymentLogs = vi.fn(response);
    TestBed.configureTestingModule({
      imports: [DeploymentLogs],
      providers: [
        { provide: DeploymentsControllerService, useValue: { getDeploymentLogs } },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'dep-1' }) } },
        },
      ],
    });
    return getDeploymentLogs;
  }

  function create() {
    const fixture = TestBed.createComponent(DeploymentLogs);
    fixture.detectChanges();
    return fixture;
  }

  const line = (time: string, message: string, priority = 6) => ({
    time,
    message,
    priority,
    unit: 'svc.service',
    server: 'srv000000001',
  });

  const page = (
    lines: DeploymentLogPageResponse['lines'],
    total = lines.length,
  ): DeploymentLogPageResponse => ({
    lines,
    total,
    page: 0,
    pageSize: 100,
    windowStart: '2026-08-18T10:00:00Z',
    windowEnd: '2026-08-25T10:00:00Z',
  });

  it('loads the first page of the last seven days, newest first', () => {
    const spy = configure(() =>
      of(
        page([line('2026-08-25T09:00:05Z', 'Started'), line('2026-08-25T09:00:00Z', 'Booting', 3)]),
      ),
    );

    const el = create().nativeElement as HTMLElement;

    expect(spy).toHaveBeenCalledWith('dep-1', 0, 100, undefined, undefined);
    const rows = el.querySelectorAll('tbody tr');
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('Started');
    // priorities up to 3 are errors, rendered as such
    expect(rows[1].querySelector('.badge')?.classList).toContain('text-bg-danger');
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
    expect(spy).toHaveBeenLastCalledWith('dep-1', 1, 100, undefined, '2026-08-25T10:00:00Z');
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
    expect(spy).toHaveBeenLastCalledWith('dep-1', 0, 100, 'error', undefined);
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

  it('shows an error when the request fails', () => {
    configure(() => throwError(() => new Error('boom')));

    const el = create().nativeElement as HTMLElement;

    expect(el.querySelector('.alert-danger')?.textContent).toContain('Could not load the logs');
  });
});
