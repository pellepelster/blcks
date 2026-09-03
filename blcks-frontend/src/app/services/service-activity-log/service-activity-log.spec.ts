import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { ServiceActivityLog } from './service-activity-log';
import { ActivityLogControllerService, ActivityLogPageResponse } from '../../api';
import { Translations } from '../../i18n';

// The tab adds one thing to the shared table: the service the route names, as the scope.
describe('ServiceActivityLog', () => {
  beforeEach(() => vi.useFakeTimers());

  afterEach(() => {
    TestBed.inject(Translations).setLocale('en');
    vi.useRealTimers();
  });

  const empty: ActivityLogPageResponse = { entries: [], total: 0, page: 0, pageSize: 50 };

  function configure() {
    const listActivityLog = vi.fn(() => of(empty));
    const listTenantActivityLog = vi.fn(() => of(empty));
    TestBed.configureTestingModule({
      imports: [ServiceActivityLog],
      providers: [
        {
          provide: ActivityLogControllerService,
          useValue: { listActivityLog, listTenantActivityLog },
        },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'svc-1' }), data: {} } },
        },
      ],
    });
    return { listActivityLog, listTenantActivityLog };
  }

  function create() {
    const fixture = TestBed.createComponent(ServiceActivityLog);
    fixture.detectChanges();
    vi.advanceTimersByTime(0);
    fixture.detectChanges();
    return fixture;
  }

  it('reads the log of the service the route names', () => {
    const { listActivityLog, listTenantActivityLog } = configure();
    create();
    expect(listActivityLog).toHaveBeenCalledWith('svc-1', 0, 50);
    expect(listTenantActivityLog).not.toHaveBeenCalled();
  });

  // The head says whose log this is, and that a rollout's entries count as the service's.
  it('says the log covers the service and its deployments', () => {
    configure();
    expect((create().nativeElement as HTMLElement).textContent).toContain(
      'this service and on each of its deployments',
    );
  });

  it('translates the description', () => {
    configure();
    TestBed.inject(Translations).setLocale('de');
    expect((create().nativeElement as HTMLElement).textContent).toContain(
      'diesem Service und an jedem seiner Deployments',
    );
  });
});
