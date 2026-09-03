import { TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { ActivityLog } from './activity-log';
import { ActivityLogControllerService, ActivityLogPageResponse } from '../../api';
import { Translations } from '../../i18n';

describe('ActivityLog', () => {
  beforeEach(() => vi.useFakeTimers());

  afterEach(() => {
    TestBed.inject(Translations).setLocale('en');
    vi.useRealTimers();
  });

  function configure(
    response: (page?: number, pageSize?: number) => Observable<ActivityLogPageResponse>,
  ) {
    const listTenantActivityLog = vi.fn(response);
    const listActivityLog = vi.fn((_entityId: string, page?: number, pageSize?: number) =>
      response(page, pageSize),
    );
    TestBed.configureTestingModule({
      imports: [ActivityLog],
      providers: [
        {
          provide: ActivityLogControllerService,
          useValue: { listTenantActivityLog, listActivityLog },
        },
      ],
    });
    return { listTenantActivityLog, listActivityLog };
  }

  // The table is polled, and the first fetch is the poll's first tick - which the scope is
  // bound before, the way a change detection pass binds it before any timer can run.
  function create(entityId?: string) {
    const fixture = TestBed.createComponent(ActivityLog);
    if (entityId !== undefined) {
      fixture.componentRef.setInput('entityId', entityId);
    }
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

  // The scope is what a tab is for: the same table, narrowed to the resource it is a tab of.
  it('reads the whole workspace when no scope is given', () => {
    const { listTenantActivityLog, listActivityLog } = configure(() => of(page([])));
    create();
    expect(listTenantActivityLog).toHaveBeenCalledWith(0, 50);
    expect(listActivityLog).not.toHaveBeenCalled();
  });

  it('reads only the given scope when there is one', () => {
    const { listTenantActivityLog, listActivityLog } = configure(() => of(page([])));
    create('svc-1');
    expect(listActivityLog).toHaveBeenCalledWith('svc-1', 0, 50);
    expect(listTenantActivityLog).not.toHaveBeenCalled();
  });

  it('keeps the scope on every later read', () => {
    const { listActivityLog } = configure((requestedPage) =>
      of(page([entry('log-1', `page ${requestedPage} entry`)], 137)),
    );

    const fixture = create('dep-1');
    const el = fixture.nativeElement as HTMLElement;

    Array.from(el.querySelectorAll<HTMLButtonElement>('.page-link'))
      .find((b) => b.textContent?.trim() === 'Next')
      ?.click();
    fixture.detectChanges();
    expect(listActivityLog).toHaveBeenLastCalledWith('dep-1', 1, 50);

    vi.advanceTimersByTime(10_000);
    expect(listActivityLog).toHaveBeenLastCalledWith('dep-1', 1, 50);
  });

  it('shows the empty state when there is no activity', () => {
    configure(() => of(page([])));
    expect((create().nativeElement as HTMLElement).textContent).toContain('No activity yet.');
  });

  it('shows an error alert when the request fails', () => {
    configure(() => throwError(() => new Error('boom')));
    expect((create().nativeElement as HTMLElement).querySelector('.alert-danger')).not.toBeNull();
  });

  // 137 entries at 50 per page is three pages, one page if the page size were mistaken
  // for the total.
  it('paginates over the total count, not the page size', () => {
    configure(() => of(page([entry('log-1', 'server created')], 137)));
    const el = create().nativeElement as HTMLElement;
    const numbered = Array.from(el.querySelectorAll('.page-link'))
      .map((link) => link.textContent?.trim())
      .filter((label) => /^\d+$/.test(label ?? ''));
    expect(numbered).toEqual(['1', '2', '3']);
  });

  it('translates the column headers', () => {
    configure(() => of(page([entry('log-1', 'server created')])));
    TestBed.inject(Translations).setLocale('de');

    const el = create().nativeElement as HTMLElement;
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
    const { listTenantActivityLog } = configure((requestedPage) =>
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

    expect(listTenantActivityLog).toHaveBeenLastCalledWith(1, 50);
    expect(el.textContent).toContain('second page entry');
    expect(el.textContent).not.toContain('first page entry');
  });

  it('refreshes the table every ten seconds', () => {
    let calls = 0;
    const { listTenantActivityLog } = configure(() =>
      of(page([entry(`log-${calls}`, `fetch ${calls++}`)])),
    );

    const fixture = create();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('fetch 0');

    vi.advanceTimersByTime(10_000);
    fixture.detectChanges();
    expect(el.textContent).toContain('fetch 1');

    vi.advanceTimersByTime(10_000);
    fixture.detectChanges();
    expect(el.textContent).toContain('fetch 2');
    expect(listTenantActivityLog).toHaveBeenCalledTimes(3);
  });

  it('keeps refreshing the page the user moved to', () => {
    const { listTenantActivityLog } = configure((requestedPage) =>
      of(page([entry('log-1', `page ${requestedPage} entry`)], 137)),
    );

    const fixture = create();
    const el = fixture.nativeElement as HTMLElement;

    Array.from(el.querySelectorAll<HTMLButtonElement>('.page-link'))
      .find((b) => b.textContent?.trim() === 'Next')
      ?.click();
    fixture.detectChanges();
    // the page change fetched right away, not at the next tick
    expect(listTenantActivityLog).toHaveBeenCalledTimes(2);
    expect(el.textContent).toContain('page 1 entry');

    vi.advanceTimersByTime(10_000);
    fixture.detectChanges();
    expect(listTenantActivityLog).toHaveBeenCalledTimes(3);
    expect(listTenantActivityLog).toHaveBeenLastCalledWith(1, 50);
  });

  it('reads again when the refresh button is pressed', () => {
    const { listTenantActivityLog } = configure(() => of(page([entry('log-1', 'server created')])));
    const fixture = create();

    fixture.nativeElement.querySelector('button')?.click();
    fixture.detectChanges();

    expect(listTenantActivityLog).toHaveBeenCalledTimes(2);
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
