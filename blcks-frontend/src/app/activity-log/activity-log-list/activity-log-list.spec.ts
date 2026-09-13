import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { ActivityLogList } from './activity-log-list';
import { ActivityLogControllerService, PagedResponseActivityLogResponse } from '../../api';
import { Translations } from '../../i18n';

// What the table itself does is ActivityLog's, and tested there. This is the page around
// it: its header, and the scope it asks for - none, which is the whole tenant.
describe('ActivityLogList', () => {
  beforeEach(() => vi.useFakeTimers());

  afterEach(() => {
    TestBed.inject(Translations).setLocale('en');
    vi.useRealTimers();
  });

  function configure() {
    const response: PagedResponseActivityLogResponse = {
      items: [
        {
          id: 'log-1',
          line: 'server created',
          severity: 'info',
          timestamp: '2026-06-21T10:00:00Z',
        },
      ],
      total: 137,
      page: 0,
      pageSize: 50,
    };
    const listTenantActivityLog = vi.fn(() => of(response));
    const listActivityLog = vi.fn(() => of(response));
    TestBed.configureTestingModule({
      imports: [ActivityLogList],
      providers: [
        {
          provide: ActivityLogControllerService,
          useValue: { listTenantActivityLog, listActivityLog },
        },
      ],
    });
    return { listTenantActivityLog, listActivityLog };
  }

  // The table is a child, so it only starts polling once the first pass has created it.
  function create() {
    const fixture = TestBed.createComponent(ActivityLogList);
    fixture.detectChanges();
    vi.advanceTimersByTime(0);
    fixture.detectChanges();
    return fixture;
  }

  it('reads the whole tenant rather than one resource', () => {
    const { listTenantActivityLog, listActivityLog } = configure();
    create();
    expect(listTenantActivityLog).toHaveBeenCalledWith(0, 50);
    expect(listActivityLog).not.toHaveBeenCalled();
  });

  it('shows the entries the tenant log answers with', () => {
    configure();
    expect((create().nativeElement as HTMLElement).textContent).toContain('server created');
  });

  // The subtitle describes what the page shows, so the total only surfaces through the paginator.
  it('describes what the page shows rather than counting its rows', () => {
    configure();
    const subtitle = (create().nativeElement as HTMLElement).querySelector('.page-subtitle');
    expect(subtitle?.textContent).toContain('Everything that happened in this account');
    expect(subtitle?.textContent).not.toContain('137');
  });

  it('translates the page title and the description', () => {
    configure();
    TestBed.inject(Translations).setLocale('de');

    const el = create().nativeElement as HTMLElement;
    expect(el.querySelector('h1')?.textContent).toContain('Protokoll');
    expect(el.querySelector('.page-subtitle')?.textContent).toContain(
      'Alles, was in diesem Konto passiert ist',
    );
  });
});
