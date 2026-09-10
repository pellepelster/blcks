import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { DeploymentActivityLogTab } from './deployment-activity-log-tab';
import { ActivityLogControllerService, PagedResponseActivityLogResponse } from '../../api';
import { Translations } from '../../i18n';

// The tab adds one thing to the shared table: the deployment the route names, as the scope.
describe('DeploymentActivityLogTab', () => {
  beforeEach(() => vi.useFakeTimers());

  afterEach(() => {
    TestBed.inject(Translations).setLocale('en');
    vi.useRealTimers();
  });

  const empty: PagedResponseActivityLogResponse = { items: [], total: 0, page: 0, pageSize: 50 };

  function configure() {
    const listActivityLog = vi.fn(() => of(empty));
    const listTenantActivityLog = vi.fn(() => of(empty));
    TestBed.configureTestingModule({
      imports: [DeploymentActivityLogTab],
      providers: [
        {
          provide: ActivityLogControllerService,
          useValue: { listActivityLog, listTenantActivityLog },
        },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'dep-1' }), data: {} } },
        },
      ],
    });
    return { listActivityLog, listTenantActivityLog };
  }

  function create() {
    const fixture = TestBed.createComponent(DeploymentActivityLogTab);
    fixture.detectChanges();
    vi.advanceTimersByTime(0);
    fixture.detectChanges();
    return fixture;
  }

  it('reads the log of the deployment the route names', () => {
    const { listActivityLog, listTenantActivityLog } = configure();
    create();
    expect(listActivityLog).toHaveBeenCalledWith('dep-1', 0, 50, undefined, undefined);
    expect(listTenantActivityLog).not.toHaveBeenCalled();
  });

  it('says the log covers this deployment', () => {
    configure();
    expect((create().nativeElement as HTMLElement).textContent).toContain(
      'What changed on this deployment',
    );
  });

  it('translates the description', () => {
    configure();
    TestBed.inject(Translations).setLocale('de');
    expect((create().nativeElement as HTMLElement).textContent).toContain(
      'an diesem Deployment geändert hat',
    );
  });
});
