import { TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { ActivityLogList } from './activity-log-list';
import { ActivityLogControllerService, ActivityLogPageResponse } from '../../api';
import { Translations } from '../../i18n';

describe('ActivityLogList', () => {
  beforeEach(() => vi.useFakeTimers());

  afterEach(() => {
    TestBed.inject(Translations).setLocale('en');
    vi.useRealTimers();
  });

  function configure(
    response: (page?: number, pageSize?: number) => Observable<ActivityLogPageResponse>,
  ) {
    const listTenantActivityLog = vi.fn(response);
    TestBed.configureTestingModule({
      imports: [ActivityLogList],
      providers: [{ provide: ActivityLogControllerService, useValue: { listTenantActivityLog } }],
    });
    return listTenantActivityLog;
  }

  // The list is polled, and the first fetch is the poll's first tick.
  function create() {
    const fixture = TestBed.createComponent(ActivityLogList);
    vi.advanceTimersByTime(0);
    fixture.detectChanges();
    return fixture;
  }

  const page = (
    entries: ActivityLogPageResponse['entries'],
    total = entries.length,
  ): ActivityLogPageResponse => ({
    entries,
    total,
    page: 0,
    pageSize: 50,
  });

  const entry = (id: string, line: string): ActivityLogPageResponse['entries'][number] => ({
    id,
    line,
    severity: 'info',
    timestamp: '2026-06-21T10:00:00Z',
  });

  it('renders an entry row with its severity, scope and message', () => {
    configure(() =>
      of(
        page([
          {
            id: 'log-1',
            line: 'server created',
            severity: 'info',
            timestamp: '2026-06-21T10:00:00Z',
            server: { id: 'srv-1', resourceId: 'abc123', name: undefined },
          },
        ]),
      ),
    );

    const el = create().nativeElement as HTMLElement;
    expect(el.textContent).toContain('server created');
    expect(el.textContent).toContain('abc123');
    expect(el.querySelector('.badge')?.textContent).toContain('info');
  });

  it('names a domain entry by its domain rather than its tenant', () => {
    configure(() =>
      of(
        page([
          {
            id: 'log-1',
            line: 'domain created',
            severity: 'info',
            timestamp: '2026-06-21T10:00:00Z',
            tenant: { id: 'tnt-1', resourceId: 'tenant1', name: 'acme' },
            domain: { id: 'dom-1', resourceId: 'domain1', name: 'site.example.com' },
          },
        ]),
      ),
    );

    const el = create().nativeElement as HTMLElement;
    expect(el.textContent).toContain('site.example.com');
    expect(el.textContent).not.toContain('acme');
  });

  it('shows the empty state when there is no activity', () => {
    configure(() => of(page([])));
    expect((create().nativeElement as HTMLElement).textContent).toContain('No activity yet.');
  });

  it('shows an error alert when the request fails', () => {
    configure(() => throwError(() => new Error('boom')));
    expect((create().nativeElement as HTMLElement).querySelector('.alert-danger')).not.toBeNull();
  });

  // The subtitle describes what the page shows, so the total only surfaces through
  // the paginator - 137 entries at 50 per page is three pages, one page if the page
  // size were mistaken for the total.
  it('paginates over the total count, not the page size', () => {
    configure(() => of(page([entry('log-1', 'server created')], 137)));
    const el = create().nativeElement as HTMLElement;
    const numbered = Array.from(el.querySelectorAll('.page-link'))
      .map((link) => link.textContent?.trim())
      .filter((label) => /^\d+$/.test(label ?? ''));
    expect(numbered).toEqual(['1', '2', '3']);
  });

  it('describes what the page shows rather than counting its rows', () => {
    configure(() => of(page([entry('log-1', 'server created')], 137)));
    const el = create().nativeElement as HTMLElement;
    expect(el.querySelector('.page-subtitle')?.textContent).toContain(
      'Follow what changed in this workspace',
    );
    expect(el.querySelector('.page-subtitle')?.textContent).not.toContain('137');
  });

  it('translates the description', () => {
    configure(() => of(page([entry('log-1', 'server created')])));
    TestBed.inject(Translations).setLocale('de');
    expect(
      (create().nativeElement as HTMLElement).querySelector('.page-subtitle')?.textContent,
    ).toContain('Verfolge, was sich in diesem Workspace');
  });

  it('translates the page title and the column headers', () => {
    configure(() => of(page([entry('log-1', 'server created')])));
    TestBed.inject(Translations).setLocale('de');

    const el = create().nativeElement as HTMLElement;
    expect(el.querySelector('h1')?.textContent).toContain('Protokoll');
    const headers = Array.from(el.querySelectorAll('th')).map((th) => th.textContent?.trim());
    expect(headers).toEqual(['Zeit', 'Level', 'Resource', 'Log']);
  });

  it('translates the empty state', () => {
    configure(() => of(page([])));
    TestBed.inject(Translations).setLocale('de');
    expect((create().nativeElement as HTMLElement).textContent).toContain(
      'Noch keine Aktivitäten.',
    );
  });

  it('shows the paginator even when everything fits on one page', () => {
    configure(() => of(page([entry('log-1', 'server created')], 3)));
    const el = create().nativeElement as HTMLElement;
    expect(el.querySelector('.pagination')).not.toBeNull();
    const items = el.querySelectorAll('.page-item');
    expect(items[0].classList.contains('disabled')).toBe(true);
    expect(items[items.length - 1].classList.contains('disabled')).toBe(true);
  });

  it('loads the next page when the paginator emits', () => {
    const spy = configure((requestedPage) =>
      of(
        requestedPage === 0
          ? page([entry('log-1', 'first page entry')], 137)
          : page([entry('log-2', 'second page entry')], 137),
      ),
    );

    const fixture = create();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('first page entry');

    Array.from(el.querySelectorAll<HTMLButtonElement>('.page-link'))
      .find((b) => b.textContent?.trim() === 'Next')
      ?.click();
    fixture.detectChanges();

    expect(spy).toHaveBeenLastCalledWith(1, 50);
    expect(el.textContent).toContain('second page entry');
    expect(el.textContent).not.toContain('first page entry');
  });

  it('refreshes the page every ten seconds', () => {
    let calls = 0;
    const spy = configure(() => of(page([entry(`log-${calls}`, `fetch ${calls++}`)])));

    const fixture = create();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('fetch 0');

    vi.advanceTimersByTime(10_000);
    fixture.detectChanges();
    expect(el.textContent).toContain('fetch 1');

    vi.advanceTimersByTime(10_000);
    fixture.detectChanges();
    expect(el.textContent).toContain('fetch 2');
    expect(spy).toHaveBeenCalledTimes(3);
  });

  it('keeps refreshing the page the user moved to', () => {
    const spy = configure((requestedPage) =>
      of(page([entry('log-1', `page ${requestedPage} entry`)], 137)),
    );

    const fixture = create();
    const el = fixture.nativeElement as HTMLElement;

    Array.from(el.querySelectorAll<HTMLButtonElement>('.page-link'))
      .find((b) => b.textContent?.trim() === 'Next')
      ?.click();
    fixture.detectChanges();
    // the page change fetched right away, not at the next tick
    expect(spy).toHaveBeenCalledTimes(2);
    expect(el.textContent).toContain('page 1 entry');

    vi.advanceTimersByTime(10_000);
    fixture.detectChanges();
    expect(spy).toHaveBeenCalledTimes(3);
    expect(spy).toHaveBeenLastCalledWith(1, 50);
  });

  it('indents a sub-entry below its parent', () => {
    configure(() =>
      of(
        page(
          [
            entry('log-1', 'creating server'),
            { ...entry('log-2', 'creating disk'), parent: 'log-1' },
          ],
          1,
        ),
      ),
    );

    const spans = create().nativeElement.querySelectorAll('tbody tr td:last-child span');

    expect(spans[0].style.paddingLeft).toBe('0rem');
    expect(spans[1].style.paddingLeft).toBe('1.25rem');
  });

  // the backend serializes a root's missing parent as null, not by leaving the field out
  it('keeps a top-level entry flush left when its parent is null', () => {
    configure(() =>
      of(
        page(
          [
            { ...entry('log-1', 'creating server'), parent: null as unknown as undefined },
            { ...entry('log-2', 'creating disk'), parent: 'log-1' },
          ],
          1,
        ),
      ),
    );

    const spans = create().nativeElement.querySelectorAll('tbody tr td:last-child span');

    expect(spans[0].style.paddingLeft).toBe('0rem');
    expect(spans[1].style.paddingLeft).toBe('1.25rem');
  });

  it('indents a sub-entry of a sub-entry one level deeper', () => {
    configure(() =>
      of(
        page(
          [
            entry('log-1', 'creating server'),
            { ...entry('log-2', 'creating disk'), parent: 'log-1' },
            { ...entry('log-3', 'formatting disk'), parent: 'log-2' },
          ],
          1,
        ),
      ),
    );

    const spans = create().nativeElement.querySelectorAll('tbody tr td:last-child span');

    expect(spans[2].style.paddingLeft).toBe('2.5rem');
  });
});
