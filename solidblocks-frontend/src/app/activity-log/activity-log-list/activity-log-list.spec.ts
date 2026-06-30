import { TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';

import { ActivityLogList } from './activity-log-list';
import { ActivityLogControllerService, ActivityLogPageResponse } from '../../api';

describe('ActivityLogList', () => {
  function configure(response: () => Observable<ActivityLogPageResponse>) {
    TestBed.configureTestingModule({
      imports: [ActivityLogList],
      providers: [
        { provide: ActivityLogControllerService, useValue: { listTenantActivityLog: response } },
      ],
    });
  }

  function create() {
    const fixture = TestBed.createComponent(ActivityLogList);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const page = (entries: ActivityLogPageResponse['entries']): ActivityLogPageResponse => ({
    entries,
    total: entries.length,
    page: 0,
    pageSize: 50,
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

    const el = create();
    expect(el.textContent).toContain('server created');
    expect(el.textContent).toContain('abc123');
    expect(el.querySelector('.badge')?.textContent).toContain('info');
  });

  it('shows the empty state when there is no activity', () => {
    configure(() => of(page([])));
    expect(create().textContent).toContain('No activity yet.');
  });

  it('shows an error alert when the request fails', () => {
    configure(() => throwError(() => new Error('boom')));
    expect(create().querySelector('.alert-danger')).not.toBeNull();
  });
});
